package com.statesave.app.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.statesave.app.R
import com.statesave.app.data.LocalKeyStore
import com.statesave.app.data.Snapshot
import com.statesave.app.data.TaskChain
import com.statesave.app.ui.MainUiState
import com.statesave.app.ui.theme.StateSaveColors
import com.statesave.app.work.PendingJobStatus
import com.statesave.app.work.PendingQuickPauseJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: MainUiState,
    onNewCapture: () -> Unit,
    onOpenSnapshot: (Snapshot) -> Unit,
    onOpenPendingDraft: (PendingQuickPauseJob) -> Unit,
    onRetryPending: (String) -> Unit,
    onDiscardPending: (String) -> Unit,
    onRefresh: () -> Unit,
    onSaveApiKey: (String) -> String?,
    onClearApiKey: () -> Unit,
    onSaveModelOrder: (List<String>) -> Unit,
    onResetModelOrder: () -> Unit,
    onUpdateServerUrl: (String) -> String?,
    onResetServerUrl: () -> Unit,
    onUndo: () -> Unit,
    onClearUndo: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var needsCheckOnly by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.undoEvent?.id) {
        val ev = uiState.undoEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = ev.message,
            actionLabel = ev.actionLabel,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) onUndo() else onClearUndo()
    }

    val filteredChains = remember(uiState.taskChains, searchQuery, needsCheckOnly) {
        val q = searchQuery.trim().lowercase()
        uiState.taskChains.filter { chain ->
            val snap = chain.latest
            val matchesFilter = !needsCheckOnly || snap.unknowns.isNotEmpty()
            val matchesQuery = q.isEmpty() ||
                chain.orderedCheckpoints.any { cp ->
                    cp.title.lowercase().contains(q) ||
                        cp.summary.lowercase().contains(q) ||
                        cp.materials.any { it.lowercase().contains(q) }
                }
            matchesFilter && matchesQuery
        }
    }

    Scaffold(
        containerColor = StateSaveColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_statesave_logo),
                            contentDescription = "StateSave logo",
                            modifier = Modifier.size(34.dp),
                        )
                        Column {
                            Text("StateSave", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = uiState.uidPreview?.let { "Ctrl+Z for real-world tasks · ID $it" }
                                    ?: "Ctrl+Z for real-world tasks",
                                style = MaterialTheme.typography.labelSmall,
                                color = StateSaveColors.TextSecondary,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showServerDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Server URL settings")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh snapshots")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StateSaveColors.Surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewCapture,
                icon = { Icon(Icons.Default.AddAPhoto, contentDescription = null) },
                text = { Text("New Capture") },
                containerColor = StateSaveColors.TealPrimary,
                contentColor = StateSaveColors.OnTealPrimary,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            BannerCard(
                errorMessage = uiState.errorMessage,
                statusMessage = uiState.statusMessage,
                onDismiss = onDismissBanner,
                onRetry = if (uiState.errorMessage != null) onRefresh else null,
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clickable { showServerDialog = true },
                shape = RoundedCornerShape(12.dp),
                color = if (uiState.hasUserApiKey) StateSaveColors.TealContainer else StateSaveColors.SurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (uiState.hasUserApiKey) StateSaveColors.OnTealContainer else StateSaveColors.TextSecondary,
                    )
                    Text(
                        text = if (uiState.hasUserApiKey) {
                            "Direct AI ready (${uiState.maskedApiKey}) · ${uiState.modelOrder.size} free-tier fallback model(s) · Tap to manage"
                        } else {
                            "Cloud Run AI ready (no key needed) · Tap ⚙️ to add your own Gemini key or reorder models."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.hasUserApiKey) StateSaveColors.OnTealContainer else StateSaveColors.TextSecondary,
                    )
                }
            }

            if (uiState.pendingJobs.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Quick Pause Drafts (${uiState.pendingJobs.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = StateSaveColors.TextSecondary,
                    )
                    uiState.pendingJobs.forEach { job ->
                        PendingDraftCard(
                            job = job,
                            onReview = { onOpenPendingDraft(job) },
                            onRetry = { onRetryPending(job.jobId) },
                            onDiscard = { onDiscardPending(job.jobId) },
                        )
                    }
                }
            }

            when {
                uiState.isLoadingList && uiState.taskChains.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = StateSaveColors.TealPrimary)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Loading saved states…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StateSaveColors.TextSecondary,
                            )
                        }
                    }
                }
                uiState.taskChains.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.History,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = StateSaveColors.TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "No saved tasks yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Snap 1–3 photos and add voice or text — or hit Quick Pause to analyze in the background.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StateSaveColors.TextSecondary,
                            )
                            Spacer(Modifier.height(20.dp))
                            Button(onClick = onNewCapture) {
                                Icon(Icons.Default.AddAPhoto, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Capture First State")
                            }
                        }
                    }
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search tasks…") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                                        }
                                    }
                                } else {
                                    null
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !needsCheckOnly,
                                    onClick = { needsCheckOnly = false },
                                    label = { Text("All (${uiState.taskChains.size})") },
                                )
                                val checkCount = uiState.taskChains.count { it.latest.unknowns.isNotEmpty() }
                                FilterChip(
                                    selected = needsCheckOnly,
                                    onClick = { needsCheckOnly = !needsCheckOnly },
                                    label = { Text("Needs Check ($checkCount)") },
                                )
                            }
                        }

                        if (filteredChains.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "No tasks match your filter.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StateSaveColors.TextSecondary,
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = 96.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(filteredChains, key = { it.rootId }) { chain ->
                                    val latest = chain.latest
                                    TaskChainCard(
                                        chain = chain,
                                        thumbnailPath = uiState.thumbnailPathsBySnapshot[latest.id]?.firstOrNull(),
                                        checkedCount = uiState.checkedStepsBySnapshot[latest.id]
                                            ?.count { it in latest.nextSteps } ?: 0,
                                        onClick = { onOpenSnapshot(latest) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        AiSettingsDialog(
            hasUserApiKey = uiState.hasUserApiKey,
            maskedApiKey = uiState.maskedApiKey,
            currentModels = uiState.modelOrder,
            currentUrl = uiState.apiBaseUrl,
            onDismiss = { showServerDialog = false },
            onSaveApiKey = onSaveApiKey,
            onClearApiKey = onClearApiKey,
            onSaveModelOrder = onSaveModelOrder,
            onResetModelOrder = onResetModelOrder,
            onSaveUrl = onUpdateServerUrl,
            onResetUrl = onResetServerUrl,
        )
    }
}

@Composable
private fun PendingDraftCard(
    job: PendingQuickPauseJob,
    onReview: () -> Unit,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    val bg = when (job.status) {
        PendingJobStatus.READY -> StateSaveColors.TealContainer
        PendingJobStatus.FAILED -> StateSaveColors.ErrorBg
        else -> StateSaveColors.SlateContainer
    }
    val fg = when (job.status) {
        PendingJobStatus.READY -> StateSaveColors.OnTealContainer
        PendingJobStatus.FAILED -> StateSaveColors.ErrorFg
        else -> StateSaveColors.OnSlateContainer
    }
    val subFg = when (job.status) {
        PendingJobStatus.READY -> StateSaveColors.OnTealContainer.copy(alpha = 0.85f)
        PendingJobStatus.FAILED -> StateSaveColors.ErrorFg.copy(alpha = 0.9f)
        else -> StateSaveColors.OnSlateContainer.copy(alpha = 0.8f)
    }
    val draft = remember(job.draftJson) { job.decodeDraft() }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        contentColor = fg,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (job.status == PendingJobStatus.READY) Modifier.clickable(onClick = onReview) else Modifier),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (job.status == PendingJobStatus.QUEUED || job.status == PendingJobStatus.ANALYZING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = StateSaveColors.TealPrimary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = when (job.status) {
                        PendingJobStatus.READY -> draft?.title ?: "Draft ready — tap to review"
                        PendingJobStatus.FAILED -> "Quick Pause failed"
                        PendingJobStatus.ANALYZING -> "Analyzing in background…"
                        else -> "Queued for analysis…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (job.status) {
                        PendingJobStatus.READY -> "Tap to review & save (${job.photoPaths.size} photo(s))"
                        PendingJobStatus.FAILED -> job.errorMessage ?: "Tap retry when online."
                        else -> job.parentTitle?.let { "Updating: $it" } ?: "Safe to lock your phone"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = subFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (job.status) {
                PendingJobStatus.READY -> TextButton(
                    onClick = onReview,
                    colors = ButtonDefaults.textButtonColors(contentColor = StateSaveColors.OnTealContainer),
                ) { Text("Review") }
                PendingJobStatus.FAILED -> {
                    TextButton(
                        onClick = onRetry,
                        colors = ButtonDefaults.textButtonColors(contentColor = StateSaveColors.ErrorFg),
                    ) { Text("Retry") }
                    IconButton(onClick = onDiscard, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Discard draft", tint = fg, modifier = Modifier.size(16.dp))
                    }
                }
                else -> IconButton(onClick = onDiscard, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel queued draft", tint = fg, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskChainCard(
    chain: TaskChain,
    thumbnailPath: String?,
    checkedCount: Int,
    onClick: () -> Unit,
) {
    val snapshot = chain.latest
    val checkpointCount = chain.orderedCheckpoints.size
    val dateText = remember(snapshot.updatedAtMillis) {
        snapshot.updatedAtMillis?.let {
            SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(it))
        } ?: "Just now"
    }
    val thumbBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = thumbnailPath,
    ) {
        value = thumbnailPath?.let { path ->
            withContext(Dispatchers.IO) {
                val file = File(path)
                if (file.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
        border = BorderStroke(1.dp, StateSaveColors.Outline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!,
                    contentDescription = "Local snapshot thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = snapshot.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = StateSaveColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = snapshot.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StateSaveColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MetaPill(
                        text = "${snapshot.completed.size} done",
                        bg = StateSaveColors.TealContainer,
                        fg = StateSaveColors.OnTealContainer,
                    )
                    MetaPill(
                        text = if (checkedCount > 0) "$checkedCount/${snapshot.nextSteps.size} next" else "${snapshot.nextSteps.size} next",
                        bg = StateSaveColors.SlateContainer,
                        fg = StateSaveColors.OnSlateContainer,
                    )
                    if (checkpointCount > 1) {
                        MetaPill(
                            text = "$checkpointCount checkpoints",
                            bg = StateSaveColors.ImageChipBg,
                            fg = StateSaveColors.ImageChipFg,
                        )
                    }
                    if (snapshot.unknowns.isNotEmpty()) {
                        Surface(
                            color = StateSaveColors.UnknownBg,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = StateSaveColors.UnknownFg,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "${snapshot.unknowns.size} check",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StateSaveColors.UnknownFg,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiSettingsDialog(
    hasUserApiKey: Boolean,
    maskedApiKey: String?,
    currentModels: List<String>,
    currentUrl: String,
    onDismiss: () -> Unit,
    onSaveApiKey: (String) -> String?,
    onClearApiKey: () -> Unit,
    onSaveModelOrder: (List<String>) -> Unit,
    onResetModelOrder: () -> Unit,
    onSaveUrl: (String) -> String?,
    onResetUrl: () -> Unit,
) {
    var apiKeyDraft by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }

    val initialOrdered = remember(currentModels) {
        val extras = LocalKeyStore.FREE_TIER_MODELS.filterNot { it in currentModels }
        currentModels + extras
    }
    var orderedModels by remember(initialOrdered) { mutableStateOf(initialOrdered) }
    var enabledModels by remember(currentModels) { mutableStateOf(currentModels.toSet()) }

    var draftUrl by remember(currentUrl) { mutableStateOf(currentUrl) }
    var urlError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI Key & Model Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Gemini API Key (On-Device Only)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (hasUserApiKey) {
                        "Saved encrypted on this phone: $maskedApiKey. Never uploaded to Firestore or any relay."
                    } else {
                        "Encrypted locally with Android Keystore (AES-256-GCM) — never uploaded, no laptop needed."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = StateSaveColors.TextSecondary,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StateSaveColors.SurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "How to get your free key (30 seconds):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "1. Tap Open Google AI Studio below & sign in with Google.\n" +
                                "2. Tap Create API key → pick a free project → copy the key (starts with AIza).\n" +
                                "3. Come back here, paste it below, and tap Save Key.\n" +
                                "4. Optional: keep multiple free models checked so the app auto-switches if one is busy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StateSaveColors.TextSecondary,
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://aistudio.google.com/apikey"),
                                )
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Open Google AI Studio")
                        }
                    }
                }
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = {
                        apiKeyDraft = it
                        keyError = null
                    },
                    label = { Text(if (hasUserApiKey) "Replace API Key" else "Paste Gemini API Key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide key" else "Show key",
                            )
                        }
                    },
                    isError = keyError != null,
                    supportingText = keyError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = apiKeyDraft.isNotBlank(),
                        onClick = {
                            val err = onSaveApiKey(apiKeyDraft)
                            if (err == null) apiKeyDraft = "" else keyError = err
                        },
                    ) { Text("Save Key") }
                    if (hasUserApiKey) {
                        TextButton(
                            onClick = onClearApiKey,
                            colors = ButtonDefaults.textButtonColors(contentColor = StateSaveColors.ErrorFg),
                        ) { Text("Remove") }
                    }
                }

                HorizontalDivider()

                Text(
                    "Free-Tier Fallback Models",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Tried top-to-bottom automatically if a model hits 429, 503, 404, or timeout.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StateSaveColors.TextSecondary,
                )
                orderedModels.forEachIndexed { idx, model ->
                    val isChecked = model in enabledModels
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { checked ->
                                val next = if (checked) enabledModels + model else enabledModels - model
                                if (next.isNotEmpty()) {
                                    enabledModels = next
                                    onSaveModelOrder(orderedModels.filter { it in next })
                                }
                            },
                        )
                        Text(
                            text = "${idx + 1}. $model",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (idx > 0) {
                            IconButton(
                                onClick = {
                                    val mutable = orderedModels.toMutableList()
                                    val item = mutable.removeAt(idx)
                                    mutable.add(idx - 1, item)
                                    orderedModels = mutable
                                    onSaveModelOrder(mutable.filter { it in enabledModels })
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Move $model up", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                TextButton(onClick = onResetModelOrder) { Text("Reset Model Order") }

                HorizontalDivider()

                Text(
                    "Relay Server URL (Fallback)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Used only when no personal API key is saved above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StateSaveColors.TextSecondary,
                )
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = {
                        draftUrl = it
                        urlError = null
                    },
                    label = { Text("API Base URL") },
                    placeholder = { Text("https://statesave-relay-754416203942.asia-south1.run.app/") },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = urlError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { urlError = onSaveUrl(draftUrl) }) { Text("Save URL") }
                    TextButton(onClick = onResetUrl) { Text("Reset URL") }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
internal fun MetaPill(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
) {
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
internal fun BannerCard(
    errorMessage: String?,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    val text = errorMessage ?: statusMessage ?: return
    val isError = errorMessage != null
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) StateSaveColors.ErrorBg else StateSaveColors.TealContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) StateSaveColors.ErrorFg else StateSaveColors.OnTealContainer,
                modifier = Modifier.weight(1f),
            )
            if (isError && onRetry != null) {
                TextButton(onClick = onRetry) { Text("Retry") }
            }
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}
