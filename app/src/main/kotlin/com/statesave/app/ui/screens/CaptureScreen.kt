package com.statesave.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.statesave.app.BuildConfig
import com.statesave.app.media.AudioPreviewPlayer
import com.statesave.app.media.AudioRecorderHelper
import com.statesave.app.media.DemoFixture
import com.statesave.app.media.MediaHelper
import com.statesave.app.ui.MainUiState
import com.statesave.app.ui.theme.StateSaveColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onCancelUpdateParent: () -> Unit,
    onAddPhoto: (File) -> Unit,
    onRemovePhoto: (Int) -> Unit,
    onAudioReady: (File?) -> Unit,
    onTypedNoteChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onFixtureSelected: (File, File, String) -> Unit,
    onAnalyze: () -> Unit,
    onQuickPause: () -> Unit,
    onError: (String) -> Unit,
    onDismissBanner: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    var cameraDeniedMsg by remember { mutableStateOf<String?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var isPlayingPreview by remember { mutableStateOf(false) }
    var showFixtureDialog by remember { mutableStateOf(false) }

    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val recorder = remember { AudioRecorderHelper(context) }
    val player = remember { AudioPreviewPlayer() }

    DisposableEffect(Unit) {
        onDispose {
            recorder.release()
            player.stop()
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordSeconds = 0
            while (isRecording && recordSeconds < 15) {
                delay(1000L)
                recordSeconds += 1
            }
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPerm = granted
        cameraDeniedMsg = if (granted) null else "Camera permission denied. Pick photos from gallery or load a debug fixture."
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPerm = granted
        if (granted) {
            runCatching {
                recorder.startRecording {
                    scope.launch {
                        val saved = recorder.stopRecording()
                        isRecording = false
                        onAudioReady(saved)
                    }
                }
                isRecording = true
            }.onFailure {
                isRecording = false
                onError("Could not start microphone recording.")
            }
        } else {
            onError("Microphone permission denied. You can still type a note or analyze photos directly.")
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null && uiState.captureMedia.photoFiles.size < 3) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { MediaHelper.copyAndCompressPhoto(context, uri) }
                }.onSuccess(onAddPhoto)
                    .onFailure { onError("Could not read selected photo.") }
            }
        }
    }

    val photos = uiState.captureMedia.photoFiles.filter { it.exists() }
    val canAddMorePhotos = photos.size < 3

    Scaffold(
        containerColor = StateSaveColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Capture Task State", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uiState.isAnalyzing) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (BuildConfig.DEBUG && MediaHelper.debugFixtures.isNotEmpty()) {
                        TextButton(
                            onClick = { showFixtureDialog = true },
                            enabled = !uiState.isAnalyzing,
                        ) {
                            Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Fixture")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StateSaveColors.Surface),
            )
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

            uiState.updatingParentSnapshot?.let { parent ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StateSaveColors.SlateContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Checkpoint Update (Before → After)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = StateSaveColors.OnSlateContainer,
                            )
                            Text(
                                "Comparing against: ${parent.title}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StateSaveColors.TextSecondary,
                            )
                        }
                        TextButton(onClick = onCancelUpdateParent, enabled = !uiState.isAnalyzing) {
                            Text("New instead")
                        }
                    }
                }
            }

            // Step 1: Multi-photo capture (1–3 shots: wide + close-up)
            Card(
                colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                border = BorderStroke(1.dp, StateSaveColors.Outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "1. Photos (${photos.size}/3)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        uiState.captureMedia.fixtureLabel?.let {
                            MetaPill(
                                text = "Fixture: $it",
                                bg = StateSaveColors.SlateContainer,
                                fg = StateSaveColors.OnSlateContainer,
                            )
                        }
                    }

                    if (canAddMorePhotos) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(StateSaveColors.SurfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (hasCameraPerm) {
                                CameraPreviewBox(
                                    imageCapture = imageCapture,
                                    lifecycleOwner = lifecycleOwner,
                                    onError = { onError("Camera preview unavailable. Use Gallery or Fixture.") },
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Icon(
                                        Icons.Default.CameraAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(36.dp),
                                        tint = StateSaveColors.TextSecondary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        cameraDeniedMsg ?: "Grant camera permission for wide + close-up shots.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StateSaveColors.TextSecondary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) }) {
                                        Text("Enable Camera")
                                    }
                                }
                            }
                        }
                    }

                    if (photos.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(photos) { idx, file ->
                                ShotThumbnail(
                                    file = file,
                                    label = if (idx == 0) "Wide #1" else "Shot #${idx + 1}",
                                    onRemove = { onRemovePhoto(idx) },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = canAddMorePhotos && !uiState.isAnalyzing,
                            onClick = {
                                if (!hasCameraPerm) {
                                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                    return@Button
                                }
                                val rawFile = File(context.cacheDir, "raw_${System.currentTimeMillis()}.jpg")
                                val opts = ImageCapture.OutputFileOptions.Builder(rawFile).build()
                                imageCapture.takePicture(
                                    opts,
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            scope.launch {
                                                runCatching {
                                                    withContext(Dispatchers.IO) {
                                                        MediaHelper.compressJpegFile(context, rawFile).also {
                                                            rawFile.delete()
                                                        }
                                                    }
                                                }.onSuccess(onAddPhoto)
                                                    .onFailure { onError("Failed to process photo.") }
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            rawFile.delete()
                                            onError("Could not take photo. Try again or use Gallery.")
                                        }
                                    },
                                )
                            },
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (photos.isEmpty()) "Snap" else "Add Shot")
                        }

                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = canAddMorePhotos && !uiState.isAnalyzing,
                            onClick = {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gallery")
                        }
                    }
                    Text(
                        "Tip: add a close-up shot (up to 3) to reduce false unknowns.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StateSaveColors.TextSecondary,
                    )
                }
            }

            // Step 2: Voice or Typed context
            Card(
                colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                border = BorderStroke(1.dp, StateSaveColors.Outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "2. Context — Voice or Text (optional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = uiState.captureMedia.typedNote,
                        onValueChange = onTypedNoteChange,
                        enabled = !uiState.isAnalyzing,
                        label = { Text("Typed note (optional)") },
                        placeholder = { Text("e.g., Wired board; sensor not connected or tested yet") },
                        minLines = 2,
                        maxLines = 4,
                        trailingIcon = if (uiState.captureMedia.typedNote.isNotEmpty() && !uiState.isAnalyzing) {
                            {
                                IconButton(onClick = { onTypedNoteChange("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear note")
                                }
                            }
                        } else {
                            null
                        },
                        supportingText = { Text("${uiState.captureMedia.typedNote.length}/1000") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val audioFile = uiState.captureMedia.audioFile
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            colors = if (isRecording) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors(
                                    containerColor = StateSaveColors.SlateSecondary,
                                    contentColor = StateSaveColors.OnSlateSecondary,
                                )
                            },
                            enabled = !uiState.isAnalyzing,
                            onClick = {
                                if (isRecording) {
                                    val saved = recorder.stopRecording()
                                    isRecording = false
                                    onAudioReady(saved)
                                } else {
                                    player.stop()
                                    isPlayingPreview = false
                                    if (!hasMicPerm) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        runCatching {
                                            recorder.startRecording {
                                                scope.launch {
                                                    val saved = recorder.stopRecording()
                                                    isRecording = false
                                                    onAudioReady(saved)
                                                }
                                            }
                                            isRecording = true
                                        }.onFailure {
                                            isRecording = false
                                            onError("Could not start microphone recording.")
                                        }
                                    }
                                }
                            },
                        ) {
                            Icon(
                                if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isRecording) "Stop (${recordSeconds}s / 15s)" else "Record")
                        }

                        if (!isRecording && audioFile != null && audioFile.exists()) {
                            OutlinedButton(
                                enabled = !uiState.isAnalyzing,
                                onClick = {
                                    if (isPlayingPreview) {
                                        player.stop()
                                        isPlayingPreview = false
                                    } else {
                                        runCatching {
                                            isPlayingPreview = true
                                            player.play(audioFile) { isPlayingPreview = false }
                                        }.onFailure {
                                            isPlayingPreview = false
                                            onError("Could not play audio preview.")
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    if (isPlayingPreview) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPlayingPreview) "Stop" else "Play")
                            }
                            IconButton(
                                enabled = !uiState.isAnalyzing,
                                onClick = {
                                    player.stop()
                                    isPlayingPreview = false
                                    onAudioReady(null)
                                },
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Clear audio")
                            }
                        }
                    }

                    if (!isRecording && audioFile != null && audioFile.exists()) {
                        Text(
                            text = "Voice note attached (${(audioFile.length() / 1024).coerceAtLeast(1)} KB)",
                            style = MaterialTheme.typography.labelSmall,
                            color = StateSaveColors.TealPrimary,
                        )
                    }
                }
            }

            // Language selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Output language:",
                    style = MaterialTheme.typography.labelLarge,
                    color = StateSaveColors.TextSecondary,
                )
                listOf("en" to "EN", "hi" to "HI", "te" to "TE").forEach { (code, label) ->
                    FilterChip(
                        selected = uiState.captureMedia.language == code,
                        onClick = { onLanguageChange(code) },
                        enabled = !uiState.isAnalyzing,
                        label = { Text(label) },
                    )
                }
            }

            // Dual actions: Quick Pause (async WorkManager) vs Analyze Now
            val hasPhoto = photos.isNotEmpty()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    enabled = hasPhoto && !isRecording && !uiState.isAnalyzing,
                    onClick = {
                        player.stop()
                        isPlayingPreview = false
                        onQuickPause()
                    },
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Quick Pause")
                }

                Button(
                    modifier = Modifier
                        .weight(1.2f)
                        .height(52.dp),
                    enabled = hasPhoto && !isRecording && !uiState.isAnalyzing,
                    onClick = {
                        player.stop()
                        isPlayingPreview = false
                        onAnalyze()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StateSaveColors.TealPrimary),
                ) {
                    if (uiState.isAnalyzing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = StateSaveColors.OnTealPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Analyzing…")
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Analyze Now")
                    }
                }
            }
            Text(
                text = "Quick Pause analyzes in the background so you can lock your phone right away — nothing saves to Firestore until you review.",
                style = MaterialTheme.typography.bodySmall,
                color = StateSaveColors.TextSecondary,
            )
        }
    }

    if (showFixtureDialog) {
        DebugFixtureDialog(
            fixtures = MediaHelper.debugFixtures,
            onDismiss = { showFixtureDialog = false },
            onSelect = { fixture ->
                showFixtureDialog = false
                player.stop()
                isPlayingPreview = false
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) { MediaHelper.loadDebugFixture(context, fixture) }
                    }.onSuccess { (photo, audio) ->
                        onFixtureSelected(photo, audio, fixture.label)
                    }.onFailure {
                        onError("Could not load fixture assets.")
                    }
                }
            },
        )
    }
}

@Composable
private fun ShotThumbnail(
    file: File,
    label: String,
    onRemove: () -> Unit,
) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, key1 = file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
        }
    }
    Box(
        modifier = Modifier
            .size(width = 112.dp, height = 84.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(StateSaveColors.SurfaceVariant),
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.65f),
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(22.dp)
                .clickable(onClick = onRemove),
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove $label",
                tint = Color.White,
                modifier = Modifier.padding(3.dp),
            )
        }
    }
}

@Composable
private fun CameraPreviewBox(
    imageCapture: ImageCapture,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener(
            {
                runCatching {
                    provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    provider?.unbindAll()
                    provider?.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageCapture,
                    )
                }.onFailure { onError() }
            },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            runCatching { provider?.unbindAll() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun DebugFixtureDialog(
    fixtures: List<DemoFixture>,
    onDismiss: () -> Unit,
    onSelect: (DemoFixture) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Load Debug Fixture") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Debug-only synthetic samples. Selecting one loads its photo + voice note and still calls real Gemini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StateSaveColors.TextSecondary,
                )
                fixtures.forEach { fixture ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(fixture) },
                        shape = RoundedCornerShape(10.dp),
                        color = StateSaveColors.SurfaceVariant,
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(fixture.label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(fixture.description, style = MaterialTheme.typography.bodySmall, color = StateSaveColors.TextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
