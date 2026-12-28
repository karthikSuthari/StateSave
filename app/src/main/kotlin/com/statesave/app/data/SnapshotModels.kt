package com.statesave.app.data

import kotlinx.serialization.Serializable

@Serializable
data class EvidenceItem(
    val task: String,
    val source: String = "user", // "image" | "audio" | "user"
    val evidence: String = "",
)

@Serializable
data class VisualHighlight(
    val label: String,
    val box_2d: List<Int>, // [ymin, xmin, ymax, xmax] normalized 0..1000
    val kind: String = "evidence", // "contradiction" | "evidence" | "remaining"
    val photoIndex: Int = 0,
)

@Serializable
data class SnapshotDraft(
    val title: String,
    val summary: String,
    val completed: List<EvidenceItem> = emptyList(),
    val inProgress: List<String> = emptyList(),
    val materials: List<String> = emptyList(),
    val nextSteps: List<String> = emptyList(),
    val unknowns: List<String> = emptyList(),
    val highlights: List<VisualHighlight> = emptyList(),
    val model: String = "gemini-4-hydrogen",
    val schemaVersion: Int = 1,
    val language: String = "en",
    val userNotes: String = "",
    val userEdited: Boolean = false,
)

data class Snapshot(
    val id: String,
    val title: String,
    val summary: String,
    val completed: List<EvidenceItem>,
    val inProgress: List<String>,
    val materials: List<String>,
    val nextSteps: List<String>,
    val unknowns: List<String>,
    val model: String,
    val schemaVersion: Int,
    val language: String,
    val userEdited: Boolean,
    val userNotes: String,
    val createdAtMillis: Long?,
    val updatedAtMillis: Long?,
) {
    fun toDraft(): SnapshotDraft = SnapshotDraft(
        title = title,
        summary = summary,
        completed = completed,
        inProgress = inProgress,
        materials = materials,
        nextSteps = nextSteps,
        unknowns = unknowns,
        model = model,
        schemaVersion = schemaVersion,
        language = language,
        userNotes = userNotes,
        userEdited = userEdited,
    )
}

@Serializable
data class ApiErrorResponse(
    val error: String = "Request failed.",
    val code: String = "UNKNOWN",
    val retryable: Boolean = true,
)

@Serializable
data class ResumeAnswer(
    val answer: String,
    val grounded: Boolean = true,
    val citations: List<String> = emptyList(),
)

/**
 * Enforces exact allowlist and field bounds matching firebase/firestore.rules
 * across EVERY list element (Firestore CEL only samples indices 0, 1, and last).
 */
object SnapshotSchema {
    const val SCHEMA_VERSION = 1L
    const val MAX_TITLE_LEN = 200
    const val MAX_SUMMARY_LEN = 2000
    const val MAX_NOTES_LEN = 2000
    const val MAX_ITEM_LEN = 500
    const val MAX_MATERIAL_LEN = 200
    const val MAX_EVIDENCE_LEN = 500
    const val MAX_LIST_ITEMS = 50
    const val MAX_MATERIALS = 100
    private val ALLOWED_SOURCES = setOf("image", "audio", "user")

    fun normalizeSource(source: String): String {
        val clean = source.trim().lowercase()
        return if (clean in ALLOWED_SOURCES) clean else "user"
    }

    fun normalizeLanguage(language: String): String {
        val clean = language.trim()
        return if (clean.length in 2..20) clean else "en"
    }

    fun sanitizeDraft(draft: SnapshotDraft): SnapshotDraft {
        val title = draft.title.trim().take(MAX_TITLE_LEN)
        val summary = draft.summary.trim().take(MAX_SUMMARY_LEN)
        require(title.isNotEmpty()) { "Title cannot be empty." }
        require(summary.isNotEmpty()) { "Summary cannot be empty." }

        val completed = draft.completed
            .mapNotNull { item ->
                val task = item.task.trim().take(MAX_ITEM_LEN)
                if (task.isEmpty()) null
                else EvidenceItem(
                    task = task,
                    source = normalizeSource(item.source),
                    evidence = item.evidence.trim().take(MAX_EVIDENCE_LEN),
                )
            }
            .take(MAX_LIST_ITEMS)

        val validHighlights = draft.highlights
            .asSequence()
            .filter { it.label.isNotBlank() && it.box_2d.size == 4 }
            .mapNotNull { h ->
                val yMin = h.box_2d[0].coerceIn(0, 1000)
                val xMin = h.box_2d[1].coerceIn(0, 1000)
                val yMax = h.box_2d[2].coerceIn(0, 1000)
                val xMax = h.box_2d[3].coerceIn(0, 1000)
                if (yMin >= yMax || xMin >= xMax) null
                else VisualHighlight(
                    label = h.label.trim().take(60),
                    box_2d = listOf(yMin, xMin, yMax, xMax),
                    kind = when (h.kind.trim().lowercase()) {
                        "contradiction", "remaining" -> h.kind.trim().lowercase()
                        else -> "evidence"
                    },
                    photoIndex = h.photoIndex.coerceIn(0, 2),
                )
            }
            .take(12)
            .toList()

        return SnapshotDraft(
            title = title,
            summary = summary,
            completed = completed,
            inProgress = cleanStrings(draft.inProgress, MAX_LIST_ITEMS, MAX_ITEM_LEN),
            materials = cleanStrings(draft.materials, MAX_MATERIALS, MAX_MATERIAL_LEN),
            nextSteps = cleanStrings(draft.nextSteps, MAX_LIST_ITEMS, MAX_ITEM_LEN),
            unknowns = cleanStrings(draft.unknowns, MAX_LIST_ITEMS, MAX_ITEM_LEN),
            highlights = validHighlights,
            model = draft.model.trim().take(100).ifEmpty { "gemini-4-hydrogen" },
            schemaVersion = 1,
            language = normalizeLanguage(draft.language),
            userNotes = draft.userNotes.trim().take(MAX_NOTES_LEN),
            userEdited = draft.userEdited,
        )
    }

    /** Exact 11 required + 3 optional keys matching firebase/firestore.rules. */
    fun toFirestoreCreateMap(draft: SnapshotDraft, serverTimestamp: Any): Map<String, Any> {
        val clean = sanitizeDraft(draft)
        return linkedMapOf(
            "title" to clean.title,
            "summary" to clean.summary,
            "completed" to clean.completed.map {
                mapOf(
                    "task" to it.task,
                    "source" to it.source,
                    "evidence" to it.evidence,
                )
            },
            "inProgress" to clean.inProgress,
            "materials" to clean.materials,
            "nextSteps" to clean.nextSteps,
            "unknowns" to clean.unknowns,
            "createdAt" to serverTimestamp,
            "updatedAt" to serverTimestamp,
            "schemaVersion" to SCHEMA_VERSION,
            "model" to clean.model,
            "language" to clean.language,
            "userEdited" to clean.userEdited,
            "userNotes" to clean.userNotes,
        )
    }

    /** Omits immutable createdAt and schemaVersion so Firestore update rule passes. */
    fun toFirestoreUpdateMap(draft: SnapshotDraft, serverTimestamp: Any): Map<String, Any> {
        val clean = sanitizeDraft(draft)
        return linkedMapOf(
            "title" to clean.title,
            "summary" to clean.summary,
            "completed" to clean.completed.map {
                mapOf(
                    "task" to it.task,
                    "source" to it.source,
                    "evidence" to it.evidence,
                )
            },
            "inProgress" to clean.inProgress,
            "materials" to clean.materials,
            "nextSteps" to clean.nextSteps,
            "unknowns" to clean.unknowns,
            "updatedAt" to serverTimestamp,
            "model" to clean.model,
            "language" to clean.language,
            "userEdited" to true,
            "userNotes" to clean.userNotes,
        )
    }

    fun parseEvidenceList(raw: Any?): List<EvidenceItem> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            when (entry) {
                is Map<*, *> -> {
                    val task = (entry["task"] as? String)?.trim().orEmpty()
                    if (task.isEmpty()) null
                    else EvidenceItem(
                        task = task,
                        source = normalizeSource((entry["source"] as? String).orEmpty()),
                        evidence = (entry["evidence"] as? String)?.trim().orEmpty(),
                    )
                }
                is String -> entry.trim().takeIf { it.isNotEmpty() }?.let {
                    EvidenceItem(task = it, source = "user", evidence = "")
                }
                else -> null
            }
        }
    }

    fun parseStringList(raw: Any?): List<String> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            when (entry) {
                is String -> entry.trim().takeIf { it.isNotEmpty() }
                is Map<*, *> -> (entry["task"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }
    }

    private fun cleanStrings(values: List<String>, maxItems: Int, maxLen: Int): List<String> =
        values.asSequence()
            .map { it.trim().take(maxLen) }
            .filter { it.isNotEmpty() }
            .take(maxItems)
            .toList()
}
