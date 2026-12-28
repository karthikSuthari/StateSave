package com.statesave.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.statesave.app.data.Snapshot
import com.statesave.app.data.VisualHighlight
import com.statesave.app.media.AudioRecorderHelper
import com.statesave.app.ui.MainUiState
import com.statesave.app.ui.components.AnnotatedPhoto
import com.statesave.app.ui.theme.StateSaveColors
import com.statesave.app.voice.TtsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ResumeScreen(
    snapshot: Snapshot,
    chainCheckpoints: List<Snapshot>,
    thumbnailPaths: List<String>,
    highlights: List<VisualHighlight>,
    parentSnapshot: Snapshot?,
    parentThumbnailPath: String?,
    checkedSteps: Set<String>,
    uiState: MainUiState,
    ttsState: TtsUiState,
    narrationText: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSaveProgress: () -> Unit,
    onUpdateState: () -> Unit,
    onOpenCheckpoint: (Snapshot) -> Unit,
    onToggleStep: (String, Boolean) -> Unit,
    onScheduleReminder: (Long, String) -> Unit,
    onAskQuestion: (String, File?) -> Unit,
    onReadAloud: (String) -> Unit,
    onListen: () -> Unit,
    onStopSpeaking: () -> Unit,
    onUndo: () -> Unit,
    onClearUndo: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var questionText by remember(snapshot.id) { mutableStateOf("") }
    var isRecordingQ by remember { mutableStateOf(false) }
    val qRecorder = remember { AudioRecorderHelper(context) }

    LaunchedEffect(uiState.undoEvent?.id) {
        val ev = uiState.undoEvent ?: return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = ev.message,
            actionLabel = ev.actionLabel,
            duration = SnackbarDuration.Short,
        )
        if (res == SnackbarResult.ActionPerformed) onUndo() else onClearUndo()
    }

    DisposableEffect(Unit) {
        onDispose { qRecorder.release() }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            runCatching {
                qRecorder.startRecording {
                    scope.launch {
                        val saved = qRecorder.stopRecording()
                        isRecordingQ = false
                        if (saved != null) onAskQuestion(questionText, saved)
                    }
                }
                isRecordingQ = true
            }.onFailure { isRecordingQ = false }
        }
    }

    val checkedInCurrentSteps = snapshot.nextSteps.count { it in checkedSteps }
    val parentThumbBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = parentThumbnailPath,
    ) {
        value = parentThumbnailPath?.let { path ->
            withContext(Dispatchers.IO) {
                val file = File(path)
                if (file.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
            }
        }
    }

    Scaffold(
        containerColor = StateSaveColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Resume Task", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, snapshot.title)
                                putExtra(Intent.EXTRA_TEXT, buildShareText(snapshot, checkedSteps))
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share snapshot"))
                        },
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share snapshot")
                    }
                    IconButton(onClick = onEdit, enabled = !uiState.isDeleting) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit snapshot")
                    }
                    IconButton(onClick = { showDeleteConfirm = true }, enabled = !uiState.isDeleting) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete snapshot")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StateSaveColors.Surface),
            )
        },
        bottomBar = {
            Surface(
                color = StateSaveColors.Surface,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        enabled = !uiState.isSaving && !uiState.isDeleting,
                        onClick = onUpdateState,
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update State")
                    }
                    Button(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        enabled = !uiState.isSaving && !uiState.isDeleting,
                        onClick = onSaveProgress,
                        colors = ButtonDefaults.buttonColors(containerColor = StateSaveColors.TealPrimary),
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = StateSaveColors.OnTealPrimary,
                            )
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (checkedInCurrentSteps > 0) "Save ($checkedInCurrentSteps)" else "Save")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BannerCard(
                errorMessage = uiState.errorMessage,
                statusMessage = uiState.statusMessage,
                onDismiss = onDismissBanner,
            )

            // Checkpoint Timeline (v1 -> v2 -> v3)
            if (chainCheckpoints.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Checkpoint Timeline (${chainCheckpoints.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = StateSaveColors.TextSecondary,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(chainCheckpoints) { idx, cp ->
                            val timeLabel = remember(cp.updatedAtMillis) {
                                cp.updatedAtMillis?.let {
                                    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))
                                } ?: ""
                            }
                            FilterChip(
                                selected = cp.id == snapshot.id,
                                onClick = { if (cp.id != snapshot.id) onOpenCheckpoint(cp) },
                                label = { Text("v${idx + 1} · $timeLabel") },
                            )
                        }
                    }
                }
            }

            // Summary, visual highlights & Before/After photos
            Card(
                colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                border = BorderStroke(1.dp, StateSaveColors.Outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        snapshot.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )

                    val primaryPath = thumbnailPaths.firstOrNull()
                    if (parentThumbBitmap != null && primaryPath != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Before", style = MaterialTheme.typography.labelSmall, color = StateSaveColors.TextSecondary, fontWeight = FontWeight.SemiBold)
                                Image(
                                    bitmap = parentThumbBitmap!!,
                                    contentDescription = "Previous checkpoint photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(130.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("After", style = MaterialTheme.typography.labelSmall, color = StateSaveColors.TealPrimary, fontWeight = FontWeight.SemiBold)
                                AnnotatedPhoto(
                                    photoPath = primaryPath,
                                    highlights = highlights.filter { it.photoIndex == 0 },
                                    height = 130.dp,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "On-device only · never uploaded",
                                style = MaterialTheme.typography.labelSmall,
                                color = StateSaveColors.TextSecondary,
                            )
                            parentSnapshot?.let { prev ->
                                TextButton(onClick = { onOpenCheckpoint(prev) }) {
                                    Text("Open previous")
                                }
                            }
                        }
                    } else if (primaryPath != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnnotatedPhoto(
                                photoPath = primaryPath,
                                highlights = highlights.filter { it.photoIndex == 0 },
                                height = 200.dp,
                            )
                            if (thumbnailPaths.size > 1) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    itemsIndexed(thumbnailPaths.drop(1)) { offset, path ->
                                        val shotIdx = offset + 1
                                        AnnotatedPhoto(
                                            photoPath = path,
                                            highlights = highlights.filter { it.photoIndex == shotIdx },
                                            height = 110.dp,
                                            modifier = Modifier.width(150.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                "On-device photo(s) & boxes only · never uploaded to cloud",
                                style = MaterialTheme.typography.labelSmall,
                                color = StateSaveColors.TextSecondary,
                            )
                        }
                    }

                    Text(
                        snapshot.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StateSaveColors.TextPrimary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MetaPill(
                            text = snapshot.model,
                            bg = StateSaveColors.SlateContainer,
                            fg = StateSaveColors.OnSlateContainer,
                        )
                        MetaPill(
                            text = snapshot.language.uppercase(),
                            bg = StateSaveColors.ImageChipBg,
                            fg = StateSaveColors.ImageChipFg,
                        )
                        if (snapshot.userEdited) {
                            MetaPill(
                                text = "Reviewed & edited",
                                bg = StateSaveColors.TealContainer,
                                fg = StateSaveColors.OnTealContainer,
                            )
                        }
                    }

                    // Subtle delayed resume reminder chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Default.Alarm,
                            contentDescription = null,
                            tint = StateSaveColors.TextSecondary,
                            modifier = Modifier
                                .size(16.dp)
                                .align(Alignment.CenterVertically),
                        )
                        Text(
                            "Remind me:",
                            style = MaterialTheme.typography.labelSmall,
                            color = StateSaveColors.TextSecondary,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        TextButton(onClick = { onScheduleReminder(1L, "1 hour") }) { Text("1h") }
                        TextButton(onClick = { onScheduleReminder(3L, "3 hours") }) { Text("3h") }
                        TextButton(onClick = { onScheduleReminder(18L, "tomorrow") }) { Text("Tomorrow") }
                    }
                }
            }

            // Offline Voice Guidance (Android TextToSpeech — zero cloud TTS)
            Card(
                colors = CardDefaults.cardColors(containerColor = StateSaveColors.TealContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, StateSaveColors.TealPrimary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Spoken Resumption (Offline)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when (ttsState) {
                            TtsUiState.Initializing -> "Checking installed offline voices…"
                            is TtsUiState.Ready -> "Ready · On-device ${ttsState.languageCode.uppercase()} voice (${ttsState.voiceLabel})"
                            is TtsUiState.Speaking -> "Speaking offline…"
                            is TtsUiState.OfflineVoiceMissing ->
                                "No offline ${ttsState.languageLabel} voice installed. Install one in Android Settings or read the text below."
                            TtsUiState.Unavailable ->
                                "Text-to-speech engine unavailable on this device. Read the guidance below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = StateSaveColors.TextSecondary,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val isSpeaking = ttsState is TtsUiState.Speaking
                        val canSpeak = ttsState is TtsUiState.Ready || ttsState is TtsUiState.Speaking
                        Button(
                            enabled = canSpeak,
                            onClick = { if (isSpeaking) onStopSpeaking() else onListen() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSpeaking) {
                                    StateSaveColors.SlateSecondary
                                } else {
                                    StateSaveColors.TealPrimary
                                },
                                contentColor = if (isSpeaking) {
                                    StateSaveColors.OnSlateSecondary
                                } else {
                                    StateSaveColors.OnTealPrimary
                                },
                            ),
                        ) {
                            Icon(
                                if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isSpeaking) "Stop" else "Listen")
                        }
                        if (ttsState is TtsUiState.OfflineVoiceMissing) {
                            OutlinedButton(
                                onClick = {
                                    val settingsIntent = Intent("com.android.settings.TTS_SETTINGS")
                                    val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                                    runCatching { context.startActivity(settingsIntent) }
                                        .onFailure { runCatching { context.startActivity(installIntent) } }
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Install Voice")
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StateSaveColors.Surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = narrationText,
                            style = MaterialTheme.typography.bodySmall,
                            color = StateSaveColors.TextSecondary,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }

            // Grounded follow-up Q&A (saved facts only — zero image upload)
            Card(
                colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                border = BorderStroke(1.dp, StateSaveColors.Outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Ask About This Task (Grounded)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Answers strictly from saved facts — never guesses missing steps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StateSaveColors.TextSecondary,
                    )
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it.take(400) },
                        enabled = !uiState.isAskingQuestion && !isRecordingQ,
                        placeholder = { Text("e.g., Did I wire the sensor yet?") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = !uiState.isAskingQuestion,
                            onClick = {
                                if (isRecordingQ) {
                                    val saved = qRecorder.stopRecording()
                                    isRecordingQ = false
                                    if (saved != null) onAskQuestion(questionText, saved)
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!granted) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        runCatching {
                                            qRecorder.startRecording {
                                                scope.launch {
                                                    val saved = qRecorder.stopRecording()
                                                    isRecordingQ = false
                                                    if (saved != null) onAskQuestion(questionText, saved)
                                                }
                                            }
                                            isRecordingQ = true
                                        }.onFailure { isRecordingQ = false }
                                    }
                                }
                            },
                        ) {
                            Icon(
                                if (isRecordingQ) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isRecordingQ) "Send Voice" else "Ask Voice")
                        }
                        Button(
                            enabled = !uiState.isAskingQuestion && !isRecordingQ && questionText.isNotBlank(),
                            onClick = { onAskQuestion(questionText, null) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StateSaveColors.SlateSecondary,
                                contentColor = StateSaveColors.OnSlateSecondary,
                            ),
                        ) {
                            if (uiState.isAskingQuestion) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = StateSaveColors.OnSlateSecondary,
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (uiState.isAskingQuestion) "Checking…" else "Ask")
                        }
                    }

                    uiState.askError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = StateSaveColors.ErrorFg)
                    }

                    uiState.resumeAnswer?.let { qa ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (qa.grounded) StateSaveColors.TealContainer.copy(alpha = 0.5f) else StateSaveColors.UnknownBg,
                            border = if (qa.grounded) null else BorderStroke(1.dp, StateSaveColors.UnknownBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // Crisp contrast badge against amber/teal card background
                                    Surface(
                                        color = StateSaveColors.BadgeSurface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (qa.grounded) StateSaveColors.UserChipFg else StateSaveColors.UnknownBorder,
                                        ),
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = if (qa.grounded) "Grounded" else "Not confirmed",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (qa.grounded) StateSaveColors.UserChipFg else StateSaveColors.UnknownFg,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                        )
                                    }
                                    val canSpeak = ttsState is TtsUiState.Ready || ttsState is TtsUiState.Speaking
                                    TextButton(
                                        enabled = canSpeak,
                                        onClick = { onReadAloud(qa.answer) },
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Read aloud")
                                    }
                                }
                                Text(qa.answer, style = MaterialTheme.typography.bodyMedium)
                                if (qa.citations.isNotEmpty()) {
                                    Text(
                                        text = qa.citations.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StateSaveColors.TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (snapshot.unknowns.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.UnknownBg),
                    border = BorderStroke(1.dp, StateSaveColors.UnknownBorder),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = StateSaveColors.UnknownFg,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Unconfirmed / Check First",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = StateSaveColors.UnknownFg,
                            )
                        }
                        snapshot.unknowns.forEach { item ->
                            Text("• $item", style = MaterialTheme.typography.bodyMedium, color = StateSaveColors.UnknownFg)
                        }
                    }
                }
            }

            if (snapshot.nextSteps.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                    border = BorderStroke(1.dp, StateSaveColors.Outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Next Steps Checklist",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (uiState.isSyncingChecks) "Syncing…" else "Auto-syncs in 2.5s",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isSyncingChecks) StateSaveColors.TealPrimary else StateSaveColors.TextSecondary,
                            )
                        }
                        snapshot.nextSteps.forEach { step ->
                            val isDone = step in checkedSteps
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleStep(step, !isDone) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isDone,
                                    onCheckedChange = { onToggleStep(step, it) },
                                )
                                Text(
                                    text = step,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (isDone) StateSaveColors.TextSecondary else StateSaveColors.TextPrimary,
                                )
                            }
                        }
                    }
                }
            }

            if (snapshot.completed.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                    border = BorderStroke(1.dp, StateSaveColors.Outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Completed (Evidence-Backed)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        snapshot.completed.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StateSaveColors.SurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    SourceChip(item.source)
                                    Text(item.task, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (item.evidence.isNotBlank()) {
                                        Text(
                                            item.evidence,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StateSaveColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (snapshot.inProgress.isNotEmpty()) {
                SimpleListCard("In Progress", snapshot.inProgress)
            }

            if (snapshot.materials.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                    border = BorderStroke(1.dp, StateSaveColors.Outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Materials", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            snapshot.materials.forEach { item ->
                                MetaPill(
                                    text = item,
                                    bg = StateSaveColors.SurfaceVariant,
                                    fg = StateSaveColors.TextPrimary,
                                )
                            }
                        }
                    }
                }
            }

            if (snapshot.userNotes.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                    border = BorderStroke(1.dp, StateSaveColors.Outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Your Notes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(snapshot.userNotes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Snapshot?") },
            text = { Text("Deletes \"${snapshot.title}\" (you'll have 5 seconds to Undo).") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

private fun buildShareText(snapshot: Snapshot, checkedSteps: Set<String>): String = buildString {
    appendLine(snapshot.title)
    appendLine(snapshot.summary)
    if (snapshot.unknowns.isNotEmpty()) {
        appendLine()
        appendLine("Check First:")
        snapshot.unknowns.forEach { appendLine("• $it") }
    }
    if (snapshot.completed.isNotEmpty()) {
        appendLine()
        appendLine("Completed:")
        snapshot.completed.forEach { appendLine("• [${it.source}] ${it.task}") }
    }
    if (snapshot.nextSteps.isNotEmpty()) {
        appendLine()
        appendLine("Next Steps:")
        snapshot.nextSteps.forEach { step ->
            val mark = if (step in checkedSteps) "[x]" else "[ ]"
            appendLine("$mark $step")
        }
    }
}.trim()

@Composable
private fun SimpleListCard(title: String, items: List<String>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
        border = BorderStroke(1.dp, StateSaveColors.Outline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            items.forEach { item ->
                Text("• $item", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
