package com.statesave.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

data class TaskChain(
    val rootId: String,
    val orderedCheckpoints: List<Snapshot>, // oldest v1 -> newest vN
) {
    val latest: Snapshot get() = orderedCheckpoints.last()
}

/**
 * Groups snapshots sharing a checkpoint lineage (v1 -> v2 -> v3) into a single task card.
 * Cycle-safe and gracefully promotes orphaned children if a parent checkpoint is deleted.
 */
fun buildTaskChains(
    snapshots: List<Snapshot>,
    parentIds: Map<String, String>,
): List<TaskChain> {
    if (snapshots.isEmpty()) return emptyList()
    val byId = snapshots.associateBy { it.id }

    fun resolveRoot(startId: String): String {
        var cur = startId
        val visited = mutableSetOf<String>()
        while (visited.add(cur)) {
            val parent = parentIds[cur]
            if (parent == null || parent !in byId) return cur
            cur = parent
        }
        // Cycle detected: pick a deterministic canonical root so every member joins one chain.
        return visited.minOrNull() ?: cur
    }

    return snapshots
        .groupBy { resolveRoot(it.id) }
        .map { (rootId, items) ->
            TaskChain(
                rootId = rootId,
                orderedCheckpoints = items.sortedWith(
                    compareBy<Snapshot> { it.updatedAtMillis ?: it.createdAtMillis ?: 0L }
                        .thenBy { it.id },
                ),
            )
        }
        .sortedByDescending { it.latest.updatedAtMillis ?: it.latest.createdAtMillis ?: 0L }
}

/**
 * Lightweight on-device store for privacy-preserving extras that NEVER go to the cloud:
 *  - Compressed local-only thumbnails (up to 3 per snapshot under filesDir/thumbs/)
 *  - Visual highlight boxes JSON (box_2d normalized 0..1000)
 *  - Persistent nextSteps checklist ticks (SharedPreferences)
 *  - Local checkpoint parent links (Before -> After lineage)
 *  - Runtime-editable API_BASE_URL override
 */
class LocalSnapshotStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("statesave_local", Context.MODE_PRIVATE)
    private val thumbsDir = File(context.filesDir, "thumbs").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    // --- Runtime API Base URL override ---

    fun getApiBaseUrl(defaultUrl: String): String =
        prefs.getString(KEY_API_BASE_URL, null)?.takeIf { it.isNotBlank() } ?: defaultUrl

    fun setApiBaseUrl(url: String) {
        prefs.edit().putString(KEY_API_BASE_URL, url).apply()
    }

    fun clearApiBaseUrl() {
        prefs.edit().remove(KEY_API_BASE_URL).apply()
    }

    // --- Local-only photo thumbnails (1..3 JPEGs per snapshot, never uploaded to Firestore) ---

    fun saveThumbnailsFromPhotos(snapshotId: String, sourcePhotos: List<File>): List<File> {
        if (snapshotId.isBlank()) return emptyList()
        val saved = mutableListOf<File>()
        sourcePhotos.take(3).forEachIndexed { index, sourcePhoto ->
            if (!sourcePhoto.exists()) return@forEachIndexed
            val dest = indexedThumbnailFile(snapshotId, index)
            val ok = writeCompressedThumb(sourcePhoto, dest)
            if (ok) saved.add(dest)
        }
        return saved
    }

    fun saveThumbnailFromPhoto(snapshotId: String, sourcePhoto: File): File? =
        saveThumbnailsFromPhotos(snapshotId, listOf(sourcePhoto)).firstOrNull()

    fun getThumbnailPaths(snapshotId: String): List<String> {
        val indexed = (0 until 3)
            .map { indexedThumbnailFile(snapshotId, it) }
            .filter { it.exists() && it.length() > 0L }
            .map { it.absolutePath }
        if (indexed.isNotEmpty()) return indexed
        // Backward compatibility with v1/v2 single-thumbnail path (<snapshotId>.jpg).
        val legacy = legacyThumbnailFile(snapshotId)
        return if (legacy.exists() && legacy.length() > 0L) listOf(legacy.absolutePath) else emptyList()
    }

    fun getThumbnailFile(snapshotId: String): File? =
        getThumbnailPaths(snapshotId).firstOrNull()?.let { File(it) }

    private fun writeCompressedThumb(sourcePhoto: File, dest: File): Boolean = runCatching {
        val decoded = BitmapFactory.decodeFile(sourcePhoto.absolutePath) ?: return false
        val maxDim = 640
        val maxSide = maxOf(decoded.width, decoded.height)
        val scaled = if (maxSide > maxDim) {
            val ratio = maxDim.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
        FileOutputStream(dest).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
        }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        true
    }.getOrDefault(false)

    // --- Local-only Gemini visual highlights (box_2d normalized 0..1000) ---

    fun saveHighlights(snapshotId: String, highlights: List<VisualHighlight>) {
        if (snapshotId.isBlank()) return
        if (highlights.isEmpty()) {
            prefs.edit().remove(highlightsKey(snapshotId)).apply()
        } else {
            prefs.edit().putString(highlightsKey(snapshotId), json.encodeToString(highlights)).apply()
        }
    }

    fun getHighlights(snapshotId: String): List<VisualHighlight> {
        val raw = prefs.getString(highlightsKey(snapshotId), null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<VisualHighlight>>(raw) }.getOrDefault(emptyList())
    }

    // --- Cleanup ---

    fun deleteLocalData(snapshotId: String) {
        legacyThumbnailFile(snapshotId).delete()
        (0 until 3).forEach { indexedThumbnailFile(snapshotId, it).delete() }
        prefs.edit()
            .remove(checklistKey(snapshotId))
            .remove(parentKey(snapshotId))
            .remove(highlightsKey(snapshotId))
            .apply()
    }

    private fun safeId(snapshotId: String): String =
        snapshotId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun legacyThumbnailFile(snapshotId: String): File =
        File(thumbsDir, "${safeId(snapshotId)}.jpg")

    private fun indexedThumbnailFile(snapshotId: String, index: Int): File =
        File(thumbsDir, "${safeId(snapshotId)}_$index.jpg")

    // --- Persistent checklist ticks (keyed by exact step text so edits stay aligned) ---

    fun getCheckedSteps(snapshotId: String): Set<String> =
        prefs.getStringSet(checklistKey(snapshotId), emptySet())?.toSet() ?: emptySet()

    fun setStepChecked(snapshotId: String, stepText: String, checked: Boolean): Set<String> {
        val updated = getCheckedSteps(snapshotId).toMutableSet()
        if (checked) updated.add(stepText) else updated.remove(stepText)
        prefs.edit().putStringSet(checklistKey(snapshotId), updated).apply()
        return updated
    }

    fun clearCheckedSteps(snapshotId: String) {
        prefs.edit().remove(checklistKey(snapshotId)).apply()
    }

    // --- Local checkpoint lineage (Before -> After without touching firestore.rules) ---

    fun setParentId(snapshotId: String, parentId: String) {
        if (snapshotId.isNotBlank() && parentId.isNotBlank() && snapshotId != parentId) {
            prefs.edit().putString(parentKey(snapshotId), parentId).apply()
        }
    }

    fun getParentId(snapshotId: String): String? =
        prefs.getString(parentKey(snapshotId), null)?.takeIf { it.isNotBlank() }

    private fun checklistKey(snapshotId: String): String = "checks_$snapshotId"
    private fun parentKey(snapshotId: String): String = "parent_$snapshotId"
    private fun highlightsKey(snapshotId: String): String = "highlights_$snapshotId"

    companion object {
        private const val KEY_API_BASE_URL = "api_base_url"
    }
}
