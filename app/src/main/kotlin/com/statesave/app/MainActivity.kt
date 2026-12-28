package com.statesave.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.statesave.app.ui.Screen
import com.statesave.app.ui.StateSaveViewModel
import com.statesave.app.ui.screens.CaptureScreen
import com.statesave.app.ui.screens.DashboardScreen
import com.statesave.app.ui.screens.ResumeScreen
import com.statesave.app.ui.screens.ReviewScreen
import com.statesave.app.ui.theme.StateSaveTheme

class MainActivity : ComponentActivity() {
    private lateinit var vm: StateSaveViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as StateSaveApp).container
        vm = ViewModelProvider(this, StateSaveViewModel.Factory(appContainer))[StateSaveViewModel::class.java]
        handleLaunchIntent(intent)

        setContent {
            val darkTheme = isSystemInDarkTheme()
            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                onDispose {}
            }
            StateSaveTheme(darkTheme = darkTheme) {
                val uiState by vm.uiState.collectAsStateWithLifecycle()
                val ttsState by vm.ttsState.collectAsStateWithLifecycle()

                BackHandler(enabled = uiState.screen !is Screen.Dashboard) {
                    vm.navigateBack()
                }

                when (val screen = uiState.screen) {
                    Screen.Dashboard -> DashboardScreen(
                        uiState = uiState,
                        onNewCapture = vm::openCapture,
                        onOpenSnapshot = vm::openResume,
                        onOpenPendingDraft = vm::openPendingDraft,
                        onRetryPending = vm::retryPendingJob,
                        onDiscardPending = vm::discardPendingJob,
                        onRefresh = vm::refreshSnapshots,
                        onSaveApiKey = vm::saveUserApiKey,
                        onClearApiKey = vm::clearUserApiKey,
                        onSaveModelOrder = vm::saveModelOrder,
                        onResetModelOrder = vm::resetModelOrder,
                        onUpdateServerUrl = vm::updateApiBaseUrl,
                        onResetServerUrl = vm::resetApiBaseUrl,
                        onUndo = vm::performUndo,
                        onClearUndo = vm::clearUndoEvent,
                        onDismissBanner = vm::clearBanner,
                    )

                    Screen.Capture -> CaptureScreen(
                        uiState = uiState,
                        onBack = vm::navigateBack,
                        onCancelUpdateParent = vm::cancelUpdateParent,
                        onAddPhoto = { file -> vm.addCapturedPhoto(file) },
                        onRemovePhoto = vm::removeCapturedPhoto,
                        onAudioReady = { file -> vm.setCapturedAudio(file) },
                        onTypedNoteChange = vm::setTypedNote,
                        onLanguageChange = vm::setCaptureLanguage,
                        onFixtureSelected = vm::setDebugFixture,
                        onAnalyze = vm::analyzeCurrentCapture,
                        onQuickPause = {
                            requestNotificationPermissionIfNeeded()
                            vm.queueQuickPause()
                        },
                        onError = vm::reportError,
                        onDismissBanner = vm::clearBanner,
                    )

                    Screen.Review -> ReviewScreen(
                        uiState = uiState,
                        onBack = vm::navigateBack,
                        onUpdateDraft = vm::updateReviewDraft,
                        onSave = vm::saveReviewedSnapshot,
                        onDismissBanner = vm::clearBanner,
                    )

                    is Screen.Resume -> {
                        val snapshot = uiState.selectedSnapshot
                            ?: uiState.snapshots.firstOrNull { it.id == screen.snapshotId }
                        if (snapshot != null) {
                            val chain = uiState.taskChains.firstOrNull { c ->
                                c.orderedCheckpoints.any { it.id == snapshot.id }
                            }
                            val parentId = uiState.parentIdBySnapshot[snapshot.id]
                            val parentSnapshot = parentId?.let { pid ->
                                uiState.snapshots.firstOrNull { it.id == pid }
                            }
                            ResumeScreen(
                                snapshot = snapshot,
                                chainCheckpoints = chain?.orderedCheckpoints ?: listOf(snapshot),
                                thumbnailPaths = uiState.thumbnailPathsBySnapshot[snapshot.id].orEmpty(),
                                highlights = uiState.highlightsBySnapshot[snapshot.id].orEmpty(),
                                parentSnapshot = parentSnapshot,
                                parentThumbnailPath = parentId?.let { uiState.thumbnailPathsBySnapshot[it]?.firstOrNull() },
                                checkedSteps = uiState.checkedStepsBySnapshot[snapshot.id].orEmpty(),
                                uiState = uiState,
                                ttsState = ttsState,
                                narrationText = vm.buildNarrationText(snapshot),
                                onBack = vm::navigateBack,
                                onEdit = { vm.openEditFromResume(snapshot) },
                                onDelete = { vm.deleteSnapshotWithUndo(snapshot) },
                                onSaveProgress = { vm.saveResumeProgress(snapshot) },
                                onUpdateState = { vm.openUpdateCapture(snapshot) },
                                onOpenCheckpoint = vm::openResume,
                                onToggleStep = { step, checked -> vm.toggleChecklistStep(snapshot, step, checked) },
                                onScheduleReminder = { hours, label ->
                                    requestNotificationPermissionIfNeeded()
                                    vm.scheduleResumeReminder(snapshot, hours, label)
                                },
                                onAskQuestion = { q, audio -> vm.askResumeQuestion(snapshot, q, audio) },
                                onReadAloud = { text -> vm.speakAnswer(text, snapshot.language) },
                                onListen = { vm.speakSnapshot(snapshot) },
                                onStopSpeaking = vm::stopSpeaking,
                                onUndo = vm::performUndo,
                                onClearUndo = vm::clearUndoEvent,
                                onDismissBanner = vm::clearBanner,
                            )
                        } else {
                            vm.navigateBack()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_QUICK_PAUSE -> vm.openCapture()
            ACTION_OPEN_PENDING_DRAFT -> intent.getStringExtra(EXTRA_PENDING_JOB_ID)?.let(vm::openPendingDraftById)
            ACTION_OPEN_SNAPSHOT -> intent.getStringExtra(EXTRA_SNAPSHOT_ID)?.let(vm::openResumeById)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    companion object {
        const val ACTION_QUICK_PAUSE = "com.statesave.app.QUICK_PAUSE"
        const val ACTION_OPEN_PENDING_DRAFT = "com.statesave.app.OPEN_PENDING_DRAFT"
        const val ACTION_OPEN_SNAPSHOT = "com.statesave.app.OPEN_SNAPSHOT"
        const val EXTRA_PENDING_JOB_ID = "pending_job_id"
        const val EXTRA_SNAPSHOT_ID = "snapshot_id"
    }
}
