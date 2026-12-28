package com.statesave.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.statesave.app.data.EvidenceItem
import com.statesave.app.data.SnapshotDraft
import com.statesave.app.ui.MainUiState
import com.statesave.app.ui.components.AnnotatedPhoto
import com.statesave.app.ui.theme.StateSaveColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onUpdateDraft: ((SnapshotDraft) -> SnapshotDraft) -> Unit,
    onSave: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val draft = uiState.reviewDraft ?: return
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = StateSaveColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (uiState.editingSnapshotId == null) "Review Draft" else "Edit Snapshot",
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uiState.isSaving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(50.dp),
                    enabled = !uiState.isSaving,
                    onClick = onSave,
                    colors = ButtonDefaults.buttonColors(containerColor = StateSaveColors.TealPrimary),
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = StateSaveColors.OnTealPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Saving to Firestore…")
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Snapshot")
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

            // Local photo preview with Gemini box_2d visual highlights
            if (uiState.reviewPhotoPaths.isNotEmpty()) {
                val primaryPath = uiState.reviewPhotoPaths.first()
                val primaryBoxes = draft.highlights.filter { it.photoIndex == 0 }
                Card(
                    colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
                    border = BorderStroke(1.dp, StateSaveColors.Outline),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AnnotatedPhoto(
                            photoPath = primaryPath,
                            highlights = primaryBoxes,
                            height = 200.dp,
                        )
                        Text(
                            text = if (uiState.reviewPhotoPaths.size > 1) {
                                "${uiState.reviewPhotoPaths.size} photos attached · stored on-device only"
                            } else {
                                "On-device photo & highlight boxes only · never uploaded to Firestore"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = StateSaveColors.TextSecondary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.title,
                onValueChange = { newVal -> onUpdateDraft { it.copy(title = newVal.take(200)) } },
                label = { Text("Task Title") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = draft.summary,
                onValueChange = { newVal -> onUpdateDraft { it.copy(summary = newVal.take(2000)) } },
                label = { Text("Summary") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            UnknownsResolveSection(
                items = draft.unknowns,
                onChange = { updated -> onUpdateDraft { it.copy(unknowns = updated) } },
                onDismissWithUndo = { index, text ->
                    onUpdateDraft { current ->
                        current.copy(unknowns = current.unknowns.filterIndexed { i, _ -> i != index })
                    }
                    scope.launch {
                        val res = snackbarHostState.showSnackbar(
                            message = "Dismissed unknown",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Short,
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            onUpdateDraft { current ->
                                val restored = current.unknowns.toMutableList()
                                restored.add(index.coerceIn(0, restored.size), text)
                                current.copy(unknowns = restored.take(50))
                            }
                        }
                    }
                },
                onMarkDone = { index, text ->
                    onUpdateDraft { current ->
                        current.copy(
                            unknowns = current.unknowns.filterIndexed { i, _ -> i != index },
                            completed = (current.completed + EvidenceItem(
                                task = text,
                                source = "user",
                                evidence = "Resolved as done during review",
                            )).take(50),
                        )
                    }
                },
                onMoveToNext = { index, text ->
                    onUpdateDraft { current ->
                        current.copy(
                            unknowns = current.unknowns.filterIndexed { i, _ -> i != index },
                            nextSteps = (current.nextSteps + text).take(50),
                        )
                    }
                },
            )

            CompletedEvidenceSection(
                items = draft.completed,
                onChange = { updated -> onUpdateDraft { it.copy(completed = updated) } },
            )

            EditableStringSection(
                title = "In Progress",
                items = draft.inProgress,
                placeholder = "Add in-progress item…",
                onChange = { updated -> onUpdateDraft { it.copy(inProgress = updated) } },
            )

            EditableStringSection(
                title = "Materials Visible / Mentioned",
                items = draft.materials,
                placeholder = "Add material…",
                onChange = { updated -> onUpdateDraft { it.copy(materials = updated) } },
            )

            EditableStringSection(
                title = "Suggested Next Steps",
                items = draft.nextSteps,
                placeholder = "Add next step…",
                onChange = { updated -> onUpdateDraft { it.copy(nextSteps = updated) } },
            )

            OutlinedTextField(
                value = draft.userNotes,
                onValueChange = { newVal -> onUpdateDraft { it.copy(userNotes = newVal.take(2000)) } },
                label = { Text("Your Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun SourceChip(source: String) {
    val (bg, fg, label) = when (source.lowercase()) {
        "image" -> Triple(StateSaveColors.ImageChipBg, StateSaveColors.ImageChipFg, "Image")
        "audio" -> Triple(StateSaveColors.AudioChipBg, StateSaveColors.AudioChipFg, "Voice")
        else -> Triple(StateSaveColors.UserChipBg, StateSaveColors.UserChipFg, "User")
    }
    MetaPill(text = label, bg = bg, fg = fg)
}

@Composable
private fun CompletedEvidenceSection(
    items: List<EvidenceItem>,
    onChange: (List<EvidenceItem>) -> Unit,
) {
    var newTask by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
        border = BorderStroke(1.dp, StateSaveColors.Outline),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Completed (${items.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (items.isEmpty()) {
                Text(
                    "No confirmed completed items yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StateSaveColors.TextSecondary,
                )
            }
            items.forEachIndexed { index, item ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StateSaveColors.SurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        IconButton(
                            onClick = { onChange(items.filterIndexed { i, _ -> i != index }) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newTask,
                    onValueChange = { newTask = it.take(500) },
                    placeholder = { Text("Add confirmed completed task…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = newTask.isNotBlank() && items.size < 50,
                    onClick = {
                        onChange(items + EvidenceItem(task = newTask.trim(), source = "user", evidence = "Added during review"))
                        newTask = ""
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Add")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnknownsResolveSection(
    items: List<String>,
    onChange: (List<String>) -> Unit,
    onDismissWithUndo: (Int, String) -> Unit,
    onMarkDone: (Int, String) -> Unit,
    onMoveToNext: (Int, String) -> Unit,
) {
    var draftText by remember { mutableStateOf("") }
    val highlightWarning = items.isNotEmpty()

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlightWarning) StateSaveColors.UnknownBg else StateSaveColors.Surface,
        ),
        border = BorderStroke(
            1.dp,
            if (highlightWarning) StateSaveColors.UnknownBorder else StateSaveColors.Outline,
        ),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (highlightWarning) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = StateSaveColors.UnknownFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "Unknowns / Check First (${items.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (highlightWarning) StateSaveColors.UnknownFg else StateSaveColors.TextPrimary,
                )
            }

            items.forEachIndexed { index, item ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = item,
                            onValueChange = { updated ->
                                onChange(items.toMutableList().also { it[index] = updated.take(500) })
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = false,
                            maxLines = 5,
                        )
                        IconButton(onClick = { onDismissWithUndo(index, item) }) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss unknown", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (item.isNotBlank()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onMarkDone(index, item.trim()) }) {
                                Text("Mark Done (User)")
                            }
                            TextButton(onClick = { onMoveToNext(index, item.trim()) }) {
                                Text("Move to Next Steps")
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it.take(500) },
                    placeholder = { Text("Add uncertain detail…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = draftText.isNotBlank() && items.size < 50,
                    onClick = {
                        onChange(items + draftText.trim())
                        draftText = ""
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Add")
                }
            }
        }
    }
}

@Composable
private fun EditableStringSection(
    title: String,
    items: List<String>,
    placeholder: String,
    onChange: (List<String>) -> Unit,
) {
    var draftText by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = StateSaveColors.Surface),
        border = BorderStroke(1.dp, StateSaveColors.Outline),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "$title (${items.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = item,
                        onValueChange = { updated ->
                            onChange(items.toMutableList().also { it[index] = updated.take(500) })
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = false,
                        maxLines = 5,
                    )
                    IconButton(onClick = { onChange(items.filterIndexed { i, _ -> i != index }) }) {
                        Icon(Icons.Default.Close, contentDescription = "Remove item", modifier = Modifier.size(18.dp))
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it.take(500) },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = draftText.isNotBlank() && items.size < 50,
                    onClick = {
                        onChange(items + draftText.trim())
                        draftText = ""
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Add")
                }
            }
        }
    }
}
