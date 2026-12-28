package com.statesave.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.statesave.app.AppContainer
import com.statesave.app.BuildConfig
import com.statesave.app.data.AnalyzeClient
import com.statesave.app.data.EvidenceItem
import com.statesave.app.data.ResumeAnswer
import com.statesave.app.data.Snapshot
import com.statesave.app.data.SnapshotDraft
import com.statesave.app.data.TaskChain
import com.statesave.app.data.VisualHighlight
import com.statesave.app.data.buildTaskChains
import com.statesave.app.voice.TtsUiState
import com.statesave.app.work.PendingJobStatus
import com.statesave.app.work.PendingQuickPauseJob
import com.statesave.app.work.QuickPauseWorker
import com.statesave.app.work.ResumeReminderWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

sealed interface Screen {
    data object Dashboard : Screen
    data object Capture : Screen
    data object Review : Screen
    data class Resume(val snapshotId: String) : Screen
}

data class CaptureDraftMedia(
    val photoFiles: List<File> = emptyList(),
    val audioFile: File? = null,
    val typedNote: String = "",
    val language: String = "en",
    val fixtureLabel: String? = null,
)

data class UndoEvent(
    val id: Long = System.currentTimeMillis(),
    val message: String,
    val actionLabel: String = "Undo",
    val kind: String, // "delete_snapshot" | "auto_promote"
)

data class MainUiState(
    val screen: Screen = Screen.Dashboard,
    val snapshots: List<Snapshot> = emptyList(),
    val taskChains: List<TaskChain> = emptyList(),
    val pendingJobs: List<PendingQuickPauseJob> = emptyList(),
    val pendingDeleteIds: Set<String> = emptySet(),
    val isLoadingList: Boolean = true,
    val isAnalyzing: Boolean = false,
    val isSaving: Boolean = false,
    val isDeleting: Boolean = false,
    val isSyncingChecks: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val undoEvent: UndoEvent? = null,
    val uidPreview: String? = null,
    val apiBaseUrl: String = BuildConfig.API_BASE_URL,
    val hasUserApiKey: Boolean = false,
    val maskedApiKey: String? = null,
    val modelOrder: List<String> = com.statesave.app.data.LocalKeyStore.FREE_TIER_MODELS,
    val captureMedia: CaptureDraftMedia = CaptureDraftMedia(),
    val reviewDraft: SnapshotDraft? = null,
    val reviewPhotoPaths: List<String> = emptyList(),
    val activePendingJobId: String? = null,
    val editingSnapshotId: String? = null,
    val selectedSnapshot: Snapshot? = null,
    val updatingParentSnapshot: Snapshot? = null,
    val thumbnailPathsBySnapshot: Map<String, List<String>> = emptyMap(),
    val highlightsBySnapshot: Map<String, List<VisualHighlight>> = emptyMap(),
    val checkedStepsBySnapshot: Map<String, Set<String>> = emptyMap(),
    val parentIdBySnapshot: Map<String, String> = emptyMap(),
    val isAskingQuestion: Boolean = false,
    val resumeAnswer: ResumeAnswer? = null,
    val askError: String? = null,
)

class StateSaveViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val repository = container.snapshotRepository
    private val analyzeClient = container.analyzeClient
    private val localStore = container.localStore
    private val localKeyStore = container.localKeyStore
    private val quickPauseStore = container.quickPauseStore
    private val workManager = WorkManager.getInstance(container.applicationContext)

    val ttsState: StateFlow<TtsUiState> = container.ttsController.state

    private val _uiState = MutableStateFlow(
        MainUiState(
            apiBaseUrl = analyzeClient.baseUrl(),
            hasUserApiKey = localKeyStore.hasApiKey(),
            maskedApiKey = localKeyStore.maskedKeyPreview(),
            modelOrder = localKeyStore.getModelOrder(),
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var deleteJobs: MutableMap<String, Job> = mutableMapOf()
    private var lastDeletedSnapshotId: String? = null
    private var autoSyncJob: Job? = null
    private var preAutoPromoteBackup: Pair<Snapshot, Set<String>>? = null

    init {
        refreshSnapshots()
        observeWorkState()
    }

    private fun observeWorkState() {
        viewModelScope.launch {
            while (true) {
                val jobs = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
                _uiState.update { state ->
                    if (state.pendingJobs == jobs) state else state.copy(pendingJobs = jobs)
                }
                val hasActive = jobs.any {
                    it.status == PendingJobStatus.QUEUED || it.status == PendingJobStatus.ANALYZING
                }
                delay(if (hasActive) 2000L else 5000L)
            }
        }
    }

    fun refreshSnapshots() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingList = true, errorMessage = null) }
            try {
                val uid = repository.ensureSignedIn()
                val items = repository.listSnapshots()
                val pending = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
                applySnapshotList(uid = uid, rawItems = items, pendingJobs = pending)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingList = false,
                        errorMessage = e.message ?: "Could not load snapshots. Check internet and retry.",
                    )
                }
            }
        }
    }

    private fun applySnapshotList(
        uid: String? = null,
        rawItems: List<Snapshot>,
        pendingJobs: List<PendingQuickPauseJob> = _uiState.value.pendingJobs,
    ) {
        val visibleItems = rawItems.filterNot { it.id in _uiState.value.pendingDeleteIds }
        val thumbs = visibleItems.associate { snap ->
            snap.id to localStore.getThumbnailPaths(snap.id)
        }
        val highlights = visibleItems.associate { snap ->
            snap.id to localStore.getHighlights(snap.id)
        }
        val checks = visibleItems.associate { snap ->
            snap.id to localStore.getCheckedSteps(snap.id)
        }
        val parents = visibleItems.mapNotNull { snap ->
            localStore.getParentId(snap.id)?.let { snap.id to it }
        }.toMap()
        val chains = buildTaskChains(visibleItems, parents)

        _uiState.update { state ->
            val refreshedSelected = state.selectedSnapshot?.let { current ->
                visibleItems.firstOrNull { it.id == current.id } ?: current
            }
            state.copy(
                uidPreview = uid?.take(8) ?: state.uidPreview,
                snapshots = visibleItems,
                taskChains = chains,
                pendingJobs = pendingJobs,
                selectedSnapshot = refreshedSelected,
                thumbnailPathsBySnapshot = thumbs,
                highlightsBySnapshot = highlights,
                checkedStepsBySnapshot = checks,
                parentIdBySnapshot = parents,
                isLoadingList = false,
            )
        }
    }

    // --- Runtime Server URL override ---

    fun updateApiBaseUrl(rawUrl: String): String? {
        val normalized = AnalyzeClient.normalizeBaseUrl(rawUrl)
            ?: return "URL must start with http:// or https:// and contain no spaces."
        analyzeClient.updateBaseUrl(normalized)
        localStore.setApiBaseUrl(normalized)
        _uiState.update {
            it.copy(apiBaseUrl = normalized, statusMessage = "Server URL updated to $normalized")
        }
        return null
    }

    fun resetApiBaseUrl() {
        localStore.clearApiBaseUrl()
        analyzeClient.updateBaseUrl(BuildConfig.API_BASE_URL)
        _uiState.update {
            it.copy(apiBaseUrl = BuildConfig.API_BASE_URL, statusMessage = "Server URL reset to default.")
        }
    }

    // --- On-device BYOK Gemini API key & free-tier model fallback order ---

    fun saveUserApiKey(rawKey: String): String? {
        val cleaned = rawKey.trim()
        if (cleaned.length < 15 || cleaned.contains(' ')) {
            return "Paste a valid Gemini API key (no spaces)."
        }
        if (!localKeyStore.setApiKey(cleaned)) {
            return "Could not encrypt key on this device. Please retry."
        }
        _uiState.update {
            it.copy(
                hasUserApiKey = true,
                maskedApiKey = localKeyStore.maskedKeyPreview(),
                errorMessage = null,
                statusMessage = "Gemini API key saved encrypted on this phone.",
            )
        }
        return null
    }

    fun clearUserApiKey() {
        localKeyStore.clearApiKey()
        _uiState.update {
            it.copy(
                hasUserApiKey = false,
                maskedApiKey = null,
                statusMessage = "Removed local API key. Using relay fallback.",
            )
        }
    }

    fun saveModelOrder(models: List<String>) {
        localKeyStore.setModelOrder(models)
        val saved = localKeyStore.getModelOrder()
        _uiState.update {
            it.copy(
                modelOrder = saved,
                statusMessage = "Model order saved (${saved.joinToString(" → ")}).",
            )
        }
    }

    fun resetModelOrder() {
        localKeyStore.resetModelOrder()
        _uiState.update {
            it.copy(
                modelOrder = localKeyStore.getModelOrder(),
                statusMessage = "Model fallback reset to default free-tier order.",
            )
        }
    }

    // --- Navigation ---

    fun openCapture() {
        container.ttsController.stop()
        _uiState.update {
            it.copy(
                screen = Screen.Capture,
                captureMedia = CaptureDraftMedia(),
                updatingParentSnapshot = null,
                activePendingJobId = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun openUpdateCapture(parent: Snapshot) {
        container.ttsController.stop()
        _uiState.update {
            it.copy(
                screen = Screen.Capture,
                captureMedia = CaptureDraftMedia(language = parent.language),
                updatingParentSnapshot = parent,
                activePendingJobId = null,
                errorMessage = null,
                statusMessage = "Checkpoint update for \"${parent.title}\".",
            )
        }
    }

    fun cancelUpdateParent() {
        _uiState.update { it.copy(updatingParentSnapshot = null, statusMessage = null) }
    }

    fun openResumeById(snapshotId: String) {
        val match = _uiState.value.snapshots.firstOrNull { it.id == snapshotId }
        if (match != null) openResume(match) else refreshSnapshots()
    }

    fun openResume(snapshot: Snapshot) {
        container.ttsController.stop()
        container.ttsController.prepareLanguage(snapshot.language)
        _uiState.update {
            it.copy(
                screen = Screen.Resume(snapshot.id),
                selectedSnapshot = snapshot,
                resumeAnswer = null,
                askError = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun openEditFromResume(snapshot: Snapshot) {
        container.ttsController.stop()
        val existingThumbs = _uiState.value.thumbnailPathsBySnapshot[snapshot.id].orEmpty()
        _uiState.update {
            it.copy(
                screen = Screen.Review,
                reviewDraft = snapshot.toDraft().copy(
                    userEdited = true,
                    highlights = _uiState.value.highlightsBySnapshot[snapshot.id].orEmpty(),
                ),
                reviewPhotoPaths = existingThumbs,
                editingSnapshotId = snapshot.id,
                activePendingJobId = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun openPendingDraft(job: PendingQuickPauseJob) {
        val draft = job.decodeDraft() ?: return
        val parentSnap = job.parentId?.let { pid ->
            _uiState.value.snapshots.firstOrNull { it.id == pid }
        }
        _uiState.update {
            it.copy(
                screen = Screen.Review,
                reviewDraft = draft,
                reviewPhotoPaths = job.photoPaths.filter { p -> File(p).exists() },
                activePendingJobId = job.jobId,
                updatingParentSnapshot = parentSnap,
                editingSnapshotId = null,
                errorMessage = null,
                statusMessage = "Background draft ready — review before saving.",
            )
        }
    }

    fun openPendingDraftById(jobId: String) {
        viewModelScope.launch {
            val job = withContext(Dispatchers.IO) { quickPauseStore.readJob(jobId) } ?: return@launch
            if (job.status == PendingJobStatus.READY) {
                openPendingDraft(job)
            }
        }
    }

    fun navigateBack() {
        container.ttsController.stop()
        _uiState.update { state ->
            when (state.screen) {
                Screen.Dashboard -> state
                Screen.Capture -> {
                    val backTo = state.updatingParentSnapshot?.let { Screen.Resume(it.id) } ?: Screen.Dashboard
                    state.copy(screen = backTo, updatingParentSnapshot = null, errorMessage = null)
                }
                Screen.Review -> {
                    val backTo = when {
                        state.activePendingJobId != null -> Screen.Dashboard
                        state.editingSnapshotId != null -> Screen.Resume(state.editingSnapshotId)
                        else -> Screen.Capture
                    }
                    state.copy(screen = backTo, activePendingJobId = null, errorMessage = null)
                }
                is Screen.Resume -> state.copy(screen = Screen.Dashboard, errorMessage = null)
            }
        }
    }

    // --- Capture media state (1..3 photos + audio + typed note + language) ---

    fun addCapturedPhoto(file: File, clearFixtureLabel: Boolean = true) {
        _uiState.update { state ->
            val updated = (state.captureMedia.photoFiles + file).take(3)
            state.copy(
                captureMedia = state.captureMedia.copy(
                    photoFiles = updated,
                    fixtureLabel = if (clearFixtureLabel) null else state.captureMedia.fixtureLabel,
                ),
                errorMessage = null,
            )
        }
    }

    fun removeCapturedPhoto(index: Int) {
        _uiState.update { state ->
            state.copy(
                captureMedia = state.captureMedia.copy(
                    photoFiles = state.captureMedia.photoFiles.filterIndexed { i, _ -> i != index },
                ),
            )
        }
    }

    fun setCapturedAudio(file: File?, clearFixtureLabel: Boolean = true) {
        _uiState.update { state ->
            state.copy(
                captureMedia = state.captureMedia.copy(
                    audioFile = file,
                    fixtureLabel = if (clearFixtureLabel) null else state.captureMedia.fixtureLabel,
                ),
                errorMessage = null,
            )
        }
    }

    fun setTypedNote(text: String) {
        _uiState.update { state ->
            state.copy(
                captureMedia = state.captureMedia.copy(typedNote = text.take(1000)),
                errorMessage = null,
            )
        }
    }

    fun setCaptureLanguage(languageCode: String) {
        val clean = when (languageCode.lowercase()) {
            "hi", "te" -> languageCode.lowercase()
            else -> "en"
        }
        _uiState.update { state ->
            state.copy(captureMedia = state.captureMedia.copy(language = clean))
        }
    }

    fun setDebugFixture(photoFile: File, audioFile: File, label: String) {
        _uiState.update {
            it.copy(
                captureMedia = it.captureMedia.copy(
                    photoFiles = listOf(photoFile),
                    audioFile = audioFile,
                    fixtureLabel = label,
                ),
                errorMessage = null,
                statusMessage = "Loaded fixture: $label (will call real Gemini)",
            )
        }
    }

    // --- Analyze Now (synchronous) ---

    fun analyzeCurrentCapture() {
        val media = _uiState.value.captureMedia
        val photos = media.photoFiles.filter { it.exists() }.take(3)
        if (photos.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Take or pick at least one photo first.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null, statusMessage = null) }
            try {
                val idToken = if (localKeyStore.hasApiKey()) "" else repository.getIdToken(forceRefresh = false)
                val cleanNote = media.typedNote.trim().takeIf { it.isNotEmpty() }
                val prevSummary = _uiState.value.updatingParentSnapshot?.let { buildPreviousStateSummary(it) }
                val draft = try {
                    analyzeClient.analyzeCapture(
                        idToken = idToken,
                        photoFiles = photos,
                        photoMime = "image/jpeg",
                        audioFile = media.audioFile,
                        audioMime = media.audioFile?.let { "audio/m4a" },
                        typedNote = cleanNote,
                        previousState = prevSummary,
                        language = media.language,
                    )
                } catch (firstErr: Exception) {
                    if (firstErr is retrofit2.HttpException && firstErr.code() == 401) {
                        val refreshed = repository.getIdToken(forceRefresh = true)
                        analyzeClient.analyzeCapture(
                            idToken = refreshed,
                            photoFiles = photos,
                            photoMime = "image/jpeg",
                            audioFile = media.audioFile,
                            audioMime = media.audioFile?.let { "audio/m4a" },
                            typedNote = cleanNote,
                            previousState = prevSummary,
                            language = media.language,
                        )
                    } else {
                        throw firstErr
                    }
                }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        reviewDraft = draft,
                        reviewPhotoPaths = photos.map { p -> p.absolutePath },
                        activePendingJobId = null,
                        editingSnapshotId = null,
                        screen = Screen.Review,
                        statusMessage = "Review details carefully before saving.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = analyzeClient.friendlyErrorMessage(e),
                    )
                }
            }
        }
    }

    // --- Quick Pause (async WorkManager queue) ---

    fun queueQuickPause() {
        val media = _uiState.value.captureMedia
        val photos = media.photoFiles.filter { it.exists() }.take(3)
        if (photos.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Take or pick at least one photo first.") }
            return
        }
        val parent = _uiState.value.updatingParentSnapshot
        val prevSummary = parent?.let { buildPreviousStateSummary(it) }

        viewModelScope.launch {
            val job = withContext(Dispatchers.IO) {
                quickPauseStore.createJob(
                    sourcePhotos = photos,
                    sourceAudio = media.audioFile,
                    typedNote = media.typedNote,
                    language = media.language,
                    parentId = parent?.id,
                    parentTitle = parent?.title,
                    previousState = prevSummary,
                )
            }
            enqueueWorker(job.jobId)
            val allJobs = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
            _uiState.update {
                it.copy(
                    pendingJobs = allJobs,
                    captureMedia = CaptureDraftMedia(),
                    updatingParentSnapshot = null,
                    screen = Screen.Dashboard,
                    statusMessage = "Quick Pause queued — safe to lock your phone!",
                )
            }
        }
    }

    fun retryPendingJob(jobId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                quickPauseStore.updateJob(jobId) {
                    it.copy(status = PendingJobStatus.QUEUED, errorMessage = null)
                }
            }
            enqueueWorker(jobId)
            val jobs = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
            _uiState.update { it.copy(pendingJobs = jobs, statusMessage = "Retrying queued draft…") }
        }
    }

    fun discardPendingJob(jobId: String) {
        viewModelScope.launch {
            workManager.cancelUniqueWork("qp_$jobId")
            withContext(Dispatchers.IO) { quickPauseStore.deleteJob(jobId) }
            val jobs = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
            _uiState.update { it.copy(pendingJobs = jobs) }
        }
    }

    private fun enqueueWorker(jobId: String) {
        val request = OneTimeWorkRequestBuilder<QuickPauseWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setInputData(workDataOf(QuickPauseWorker.KEY_JOB_ID to jobId))
            .build()
        workManager.enqueueUniqueWork("qp_$jobId", ExistingWorkPolicy.REPLACE, request)
    }

    // --- Resume Reminders (WorkManager delayed notification) ---

    fun scheduleResumeReminder(snapshot: Snapshot, delayHours: Long, label: String) {
        val request = OneTimeWorkRequestBuilder<ResumeReminderWorker>()
            .setInitialDelay(delayHours, TimeUnit.HOURS)
            .setInputData(
                workDataOf(
                    ResumeReminderWorker.KEY_SNAPSHOT_ID to snapshot.id,
                    ResumeReminderWorker.KEY_TITLE to snapshot.title,
                ),
            )
            .build()
        workManager.enqueueUniqueWork("remind_${snapshot.id}", ExistingWorkPolicy.REPLACE, request)
        _uiState.update {
            it.copy(statusMessage = "Reminder set for $label.")
        }
    }

    // --- Review edits & Firestore save ---

    fun updateReviewDraft(transform: (SnapshotDraft) -> SnapshotDraft) {
        _uiState.update { state ->
            val current = state.reviewDraft ?: return@update state
            state.copy(reviewDraft = transform(current).copy(userEdited = true))
        }
    }

    fun saveReviewedSnapshot() {
        val draft = _uiState.value.reviewDraft ?: return
        val editingId = _uiState.value.editingSnapshotId
        val parentSnap = _uiState.value.updatingParentSnapshot
        val pendingJobId = _uiState.value.activePendingJobId
        val photoFiles = _uiState.value.reviewPhotoPaths.map { File(it) }.filter { it.exists() }
        if (draft.title.isBlank() || draft.summary.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Title and summary cannot be empty.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val saved = if (editingId == null) {
                    repository.createSnapshot(draft)
                } else {
                    repository.updateSnapshot(editingId, draft)
                }
                if (editingId == null && photoFiles.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        localStore.saveThumbnailsFromPhotos(saved.id, photoFiles)
                    }
                }
                localStore.saveHighlights(saved.id, draft.highlights)
                if (editingId == null && parentSnap != null) {
                    localStore.setParentId(saved.id, parentSnap.id)
                }
                if (pendingJobId != null) {
                    withContext(Dispatchers.IO) { quickPauseStore.deleteJob(pendingJobId) }
                }
                val updatedList = repository.listSnapshots()
                val pending = withContext(Dispatchers.IO) { quickPauseStore.listJobs() }
                applySnapshotList(rawItems = updatedList, pendingJobs = pending)
                container.ttsController.prepareLanguage(saved.language)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        selectedSnapshot = saved,
                        updatingParentSnapshot = null,
                        activePendingJobId = null,
                        reviewDraft = null,
                        reviewPhotoPaths = emptyList(),
                        editingSnapshotId = null,
                        screen = Screen.Resume(saved.id),
                        statusMessage = when {
                            editingId != null -> "Snapshot updated."
                            parentSnap != null -> "Checkpoint saved (Before → After linked)."
                            else -> "Snapshot saved."
                        },
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = e.message ?: "Could not save snapshot to Firestore.",
                    )
                }
            }
        }
    }

    // --- Delete with 5-second Undo ---

    fun deleteSnapshotWithUndo(snapshot: Snapshot) {
        container.ttsController.stop()
        val id = snapshot.id
        deleteJobs[id]?.cancel()
        lastDeletedSnapshotId = id

        val remaining = _uiState.value.snapshots.filterNot { it.id == id }
        val updatedPendingIds = _uiState.value.pendingDeleteIds + id
        _uiState.update {
            it.copy(
                pendingDeleteIds = updatedPendingIds,
                selectedSnapshot = if (it.selectedSnapshot?.id == id) null else it.selectedSnapshot,
                screen = Screen.Dashboard,
                undoEvent = UndoEvent(
                    message = "Deleted \"${snapshot.title}\"",
                    actionLabel = "Undo",
                    kind = "delete_snapshot",
                ),
            )
        }
        applySnapshotList(rawItems = remaining)

        deleteJobs[id] = viewModelScope.launch {
            delay(5000L)
            try {
                repository.deleteSnapshot(id)
                localStore.deleteLocalData(id)
                _uiState.update { state ->
                    state.copy(pendingDeleteIds = state.pendingDeleteIds - id)
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        pendingDeleteIds = state.pendingDeleteIds - id,
                        errorMessage = e.message ?: "Could not delete snapshot.",
                    )
                }
                refreshSnapshots()
            } finally {
                deleteJobs.remove(id)
            }
        }
    }

    fun performUndo() {
        val event = _uiState.value.undoEvent ?: return
        _uiState.update { it.copy(undoEvent = null) }
        when (event.kind) {
            "delete_snapshot" -> {
                val id = lastDeletedSnapshotId ?: return
                deleteJobs[id]?.cancel()
                deleteJobs.remove(id)
                _uiState.update { it.copy(pendingDeleteIds = it.pendingDeleteIds - id) }
                refreshSnapshots()
            }
            "auto_promote" -> {
                val (prevSnapshot, prevChecks) = preAutoPromoteBackup ?: return
                preAutoPromoteBackup = null
                viewModelScope.launch {
                    try {
                        prevChecks.forEach { step ->
                            localStore.setStepChecked(prevSnapshot.id, step, true)
                        }
                        val restored = repository.updateSnapshot(prevSnapshot.id, prevSnapshot.toDraft())
                        val updatedList = repository.listSnapshots()
                        applySnapshotList(rawItems = updatedList)
                        _uiState.update {
                            it.copy(selectedSnapshot = restored, statusMessage = "Checklist change undone.")
                        }
                    } catch (e: Exception) {
                        _uiState.update { it.copy(errorMessage = "Could not undo checklist sync.") }
                    }
                }
            }
        }
    }

    fun clearUndoEvent() {
        _uiState.update { it.copy(undoEvent = null) }
    }

    // --- Checklist ticks (instant local + debounced 2.5s auto-sync to Firestore) ---

    fun toggleChecklistStep(snapshot: Snapshot, stepText: String, checked: Boolean) {
        val updated = localStore.setStepChecked(snapshot.id, stepText, checked)
        _uiState.update { state ->
            state.copy(checkedStepsBySnapshot = state.checkedStepsBySnapshot + (snapshot.id to updated))
        }
        autoSyncJob?.cancel()
        if (updated.any { it in snapshot.nextSteps }) {
            autoSyncJob = viewModelScope.launch {
                delay(2500L)
                saveResumeProgressInternal(snapshot, isAuto = true)
            }
        }
    }

    fun saveResumeProgress(snapshot: Snapshot) {
        autoSyncJob?.cancel()
        viewModelScope.launch {
            saveResumeProgressInternal(snapshot, isAuto = false)
        }
    }

    private suspend fun saveResumeProgressInternal(snapshot: Snapshot, isAuto: Boolean) {
        val checked = _uiState.value.checkedStepsBySnapshot[snapshot.id].orEmpty()
        val promotedSteps = snapshot.nextSteps.filter { it in checked }
        if (isAuto && promotedSteps.isEmpty()) return

        val remainingSteps = snapshot.nextSteps.filter { it !in checked }
        val newCompleted = snapshot.completed + promotedSteps.map { step ->
            EvidenceItem(
                task = step,
                source = "user",
                evidence = if (isAuto) "Checked off on Resume (auto-synced)" else "Marked done on Resume checklist",
            )
        }
        val updatedDraft = snapshot.toDraft().copy(
            completed = newCompleted.take(50),
            nextSteps = remainingSteps,
            userEdited = true,
        )

        if (isAuto) {
            preAutoPromoteBackup = snapshot to promotedSteps.toSet()
        }

        _uiState.update {
            it.copy(
                isSaving = !isAuto,
                isSyncingChecks = isAuto,
                errorMessage = null,
            )
        }
        try {
            val saved = repository.updateSnapshot(snapshot.id, updatedDraft)
            if (promotedSteps.isNotEmpty()) {
                localStore.clearCheckedSteps(snapshot.id)
            }
            val updatedList = repository.listSnapshots()
            applySnapshotList(rawItems = updatedList)
            _uiState.update {
                it.copy(
                    isSaving = false,
                    isSyncingChecks = false,
                    selectedSnapshot = saved,
                    undoEvent = if (isAuto && promotedSteps.isNotEmpty()) {
                        UndoEvent(
                            message = "Marked ${promotedSteps.size} step(s) done",
                            actionLabel = "Undo",
                            kind = "auto_promote",
                        )
                    } else {
                        it.undoEvent
                    },
                    statusMessage = when {
                        isAuto -> null
                        promotedSteps.isNotEmpty() -> "Saved ${promotedSteps.size} completed step(s) to Firestore."
                        else -> "Snapshot saved to Firestore."
                    },
                )
            }
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isSaving = false,
                    isSyncingChecks = false,
                    errorMessage = e.message ?: "Could not save progress to Firestore.",
                )
            }
        }
    }

    private fun buildPreviousStateSummary(parent: Snapshot): String = buildString {
        appendLine("Title: ${parent.title}")
        appendLine("Summary: ${parent.summary}")
        if (parent.completed.isNotEmpty()) {
            appendLine("Completed: ${parent.completed.joinToString("; ") { "${it.task} (${it.source})" }}")
        }
        if (parent.inProgress.isNotEmpty()) {
            appendLine("In Progress: ${parent.inProgress.joinToString("; ")}")
        }
        if (parent.nextSteps.isNotEmpty()) {
            appendLine("Planned Next Steps: ${parent.nextSteps.joinToString("; ")}")
        }
        if (parent.unknowns.isNotEmpty()) {
            appendLine("Previous Unknowns: ${parent.unknowns.joinToString("; ")}")
        }
    }.trim().take(2000)

    // --- Offline TTS & Grounded Q&A ---

    fun speakSnapshot(snapshot: Snapshot) {
        container.ttsController.speakSnapshot(snapshot)
    }

    fun speakAnswer(text: String, languageCode: String) {
        container.ttsController.speakText(text, languageCode, "qa_answer")
    }

    fun askResumeQuestion(snapshot: Snapshot, question: String, audioFile: File?) {
        val cleanQ = question.trim().takeIf { it.isNotEmpty() }
        if (cleanQ == null && (audioFile == null || !audioFile.exists())) {
            _uiState.update { it.copy(askError = "Type or record a question first.") }
            return
        }

        val contextText = buildPreviousStateSummary(snapshot)
        viewModelScope.launch {
            _uiState.update { it.copy(isAskingQuestion = true, askError = null, resumeAnswer = null) }
            try {
                val idToken = if (localKeyStore.hasApiKey()) "" else repository.getIdToken(forceRefresh = false)
                val answer = try {
                    analyzeClient.askResumeQuestion(
                        idToken = idToken,
                        snapshotContext = contextText,
                        question = cleanQ,
                        audioFile = audioFile,
                        language = snapshot.language,
                    )
                } catch (firstErr: Exception) {
                    if (firstErr is retrofit2.HttpException && firstErr.code() == 401) {
                        val refreshed = repository.getIdToken(forceRefresh = true)
                        analyzeClient.askResumeQuestion(
                            idToken = refreshed,
                            snapshotContext = contextText,
                            question = cleanQ,
                            audioFile = audioFile,
                            language = snapshot.language,
                        )
                    } else {
                        throw firstErr
                    }
                }
                _uiState.update { it.copy(isAskingQuestion = false, resumeAnswer = answer) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAskingQuestion = false,
                        askError = analyzeClient.friendlyErrorMessage(e),
                    )
                }
            }
        }
    }

    fun stopSpeaking() {
        container.ttsController.stop()
    }

    fun buildNarrationText(snapshot: Snapshot): String =
        container.ttsController.buildNarration(snapshot)

    fun clearBanner() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun reportError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    override fun onCleared() {
        super.onCleared()
        autoSyncJob?.cancel()
        container.ttsController.shutdown()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            StateSaveViewModel(container) as T
    }
}
