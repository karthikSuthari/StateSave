package com.statesave.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class EvidenceItem(
    val task: String,
    val source: String,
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
)

@Serializable
data class ApiError(
    val error: String,
    val code: String,
    val retryable: Boolean = false,
)

@Serializable
data class HealthResponse(
    val status: String,
    val model: String,
    val models: List<String> = listOf(model),
    val configured: Boolean,
    val service: String = "statesave-relay-cloudrun",
)

@Serializable
data class ResumeAnswer(
    val answer: String,
    val grounded: Boolean = true,
    val citations: List<String> = emptyList(),
)

object SnapshotValidation {
    const val MAX_PHOTOS = 3
    const val MAX_PHOTO_BYTES = 3 * 1024 * 1024
    const val MAX_TOTAL_PHOTO_BYTES = 6 * 1024 * 1024
    const val MAX_AUDIO_BYTES = 2 * 1024 * 1024
    const val MAX_HIGHLIGHTS = 12
    const val MAX_TYPED_NOTE_LEN = 1000
    const val MAX_PREVIOUS_STATE_LEN = 2000
    const val MAX_QUESTION_LEN = 400
    const val MAX_TITLE_LEN = 200
    const val MAX_SUMMARY_LEN = 2000
    const val MAX_ITEM_LEN = 500
    const val MAX_MATERIAL_LEN = 200
    const val MAX_SOURCE_LEN = 50
    const val MAX_EVIDENCE_LEN = 500
    const val MAX_LIST_ITEMS = 50
    const val MAX_MATERIALS = 100
    const val SCHEMA_VERSION = 1

    private val allowedImageMimes = setOf(
        "image/jpeg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
    )

    private val allowedAudioMimes = setOf(
        "audio/m4a",
        "audio/wav",
        "audio/aac",
        "audio/mp3",
        "audio/mpeg",
        "audio/ogg",
        "audio/webm",
        "audio/flac",
    )

    private val allowedSources = setOf("image", "audio", "user")

    fun normalizeImageMime(rawMime: String?, fileName: String?): String? {
        val cleaned = rawMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val candidate = when {
            cleaned == "image/jpg" -> "image/jpeg"
            cleaned.isNotEmpty() && cleaned != "application/octet-stream" -> cleaned
            else -> when (fileName?.substringAfterLast('.', "")?.lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                else -> ""
            }
        }
        return candidate.takeIf { it in allowedImageMimes }
    }

    /**
     * Gemini Interactions API AudioContent accepts audio/m4a (not audio/mp4).
     * Android MediaRecorder commonly reports audio/mp4 for MPEG-4/AAC .m4a files.
     */
    fun normalizeAudioMime(rawMime: String?, fileName: String?): String? {
        val cleaned = rawMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val candidate = when {
            cleaned in setOf("audio/mp4", "audio/x-m4a", "audio/mp4a-latm", "audio/m4a") -> "audio/m4a"
            cleaned in setOf("audio/x-wav", "audio/wave", "audio/vnd.wave") -> "audio/wav"
            cleaned.isNotEmpty() && cleaned != "application/octet-stream" -> cleaned
            else -> when (fileName?.substringAfterLast('.', "")?.lowercase()) {
                "m4a", "mp4" -> "audio/m4a"
                "wav" -> "audio/wav"
                "aac" -> "audio/aac"
                "mp3" -> "audio/mp3"
                "ogg" -> "audio/ogg"
                "webm" -> "audio/webm"
                "flac" -> "audio/flac"
                else -> ""
            }
        }
        return candidate.takeIf { it in allowedAudioMimes }
    }

    fun normalizeLanguage(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.matches(Regex("^[A-Za-z]{2,8}(-[A-Za-z0-9]{2,8})?$")) && trimmed.length <= 20) {
            trimmed
        } else {
            "en"
        }
    }

    fun normalizeTypedNote(raw: String?): String? =
        raw?.trim()?.take(MAX_TYPED_NOTE_LEN)?.takeIf { it.isNotEmpty() }

    fun normalizePreviousState(raw: String?): String? =
        raw?.trim()?.take(MAX_PREVIOUS_STATE_LEN)?.takeIf { it.isNotEmpty() }

    fun normalizeQuestion(raw: String?): String? =
        raw?.trim()?.take(MAX_QUESTION_LEN)?.takeIf { it.isNotEmpty() }

    fun validateResumeAnswer(raw: ResumeAnswer): ResumeAnswer {
        val answer = raw.answer.trim().take(1000)
        require(answer.isNotEmpty()) { "Model returned empty answer" }
        val citations = raw.citations
            .asSequence()
            .map { it.trim().take(200) }
            .filter { it.isNotEmpty() }
            .take(5)
            .toList()
        return ResumeAnswer(answer = answer, grounded = raw.grounded, citations = citations)
    }

    fun validateAndClampDraft(
        raw: SnapshotDraft,
        model: String,
        language: String,
        photoCount: Int = 1,
    ): SnapshotDraft {
        val title = raw.title.trim().take(MAX_TITLE_LEN)
        val summary = raw.summary.trim().take(MAX_SUMMARY_LEN)
        require(title.isNotEmpty()) { "Model returned empty title" }
        require(summary.isNotEmpty()) { "Model returned empty summary" }

        val completed = raw.completed
            .asSequence()
            .mapNotNull { item ->
                val task = item.task.trim().take(MAX_ITEM_LEN)
                if (task.isEmpty()) return@mapNotNull null
                val sourceRaw = item.source.trim().lowercase().take(MAX_SOURCE_LEN)
                val source = if (sourceRaw in allowedSources) sourceRaw else "unknown"
                val safeSource = if (source == "unknown") "user" else source
                val evidence = item.evidence.trim().take(MAX_EVIDENCE_LEN).ifEmpty {
                    if (source == "unknown") "Source unconfirmed by model" else ""
                }
                EvidenceItem(task = task, source = safeSource, evidence = evidence)
            }
            .take(MAX_LIST_ITEMS)
            .toList()

        val inProgress = cleanStrings(raw.inProgress, MAX_LIST_ITEMS, MAX_ITEM_LEN)
        val materials = cleanStrings(raw.materials, MAX_MATERIALS, MAX_MATERIAL_LEN)
        val nextSteps = cleanStrings(raw.nextSteps, MAX_LIST_ITEMS, MAX_ITEM_LEN)
        val unknowns = cleanStrings(raw.unknowns, MAX_LIST_ITEMS, MAX_ITEM_LEN)

        val validPhotoMax = (photoCount.coerceAtLeast(1) - 1)
        val highlights = raw.highlights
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
                    photoIndex = h.photoIndex.coerceIn(0, validPhotoMax),
                )
            }
            .take(MAX_HIGHLIGHTS)
            .toList()

        return SnapshotDraft(
            title = title,
            summary = summary,
            completed = completed,
            inProgress = inProgress,
            materials = materials,
            nextSteps = nextSteps,
            unknowns = unknowns,
            highlights = highlights,
            model = model.trim().take(100).ifEmpty { "gemini-4-hydrogen" },
            schemaVersion = SCHEMA_VERSION,
            language = normalizeLanguage(language),
        )
    }

    private fun cleanStrings(values: List<String>, maxItems: Int, maxLen: Int): List<String> =
        values.asSequence()
            .map { it.trim().take(maxLen) }
            .filter { it.isNotEmpty() }
            .take(maxItems)
            .toList()

    /**
     * Extracts trailing model_output text from the Interactions API v1 steps[] response.
     */
    fun extractTextFromInteraction(rawBody: String, json: Json): String {
        val root = json.parseToJsonElement(rawBody).jsonObject
        val steps = root["steps"]?.jsonArray
            ?: throw IllegalStateException("Missing steps array in Gemini response")

        val trailingTextParts = mutableListOf<String>()
        for (i in steps.lastIndex downTo 0) {
            val step = steps[i] as? JsonObject ?: continue
            val stepType = step["type"]?.jsonPrimitive?.contentOrNull
            if (stepType == "model_output") {
                val content = step["content"] as? JsonArray ?: continue
                val stepTexts = mutableListOf<String>()
                for (part in content) {
                    val obj = part as? JsonObject ?: continue
                    if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") {
                        val text = (obj["text"] as? JsonPrimitive)?.contentOrNull
                        if (!text.isNullOrBlank()) stepTexts.add(text)
                    }
                }
                if (stepTexts.isNotEmpty()) {
                    trailingTextParts.add(stepTexts.joinToString("\n"))
                    break
                }
            }
        }

        val joined = trailingTextParts.joinToString("\n").trim()
        if (joined.isEmpty()) {
            throw IllegalStateException("Gemini returned no model_output text")
        }
        return stripMarkdownFences(joined)
    }

    private fun stripMarkdownFences(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val withoutFirst = trimmed.substringAfter('\n', missingDelimiterValue = trimmed)
        val withoutLast = withoutFirst.substringBeforeLast("```", missingDelimiterValue = withoutFirst)
        return withoutLast.trim()
    }
}
