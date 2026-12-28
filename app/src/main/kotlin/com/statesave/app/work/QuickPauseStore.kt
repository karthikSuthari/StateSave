package com.statesave.app.work

import android.content.Context
import com.statesave.app.data.SnapshotDraft
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

object PendingJobStatus {
    const val QUEUED = "QUEUED"
    const val ANALYZING = "ANALYZING"
    const val READY = "READY"
    const val FAILED = "FAILED"
}

@Serializable
data class PendingQuickPauseJob(
    val jobId: String,
    val createdAtMillis: Long,
    val status: String = PendingJobStatus.QUEUED,
    val photoPaths: List<String> = emptyList(),
    val audioPath: String? = null,
    val typedNote: String? = null,
    val language: String = "en",
    val parentId: String? = null,
    val parentTitle: String? = null,
    val previousState: String? = null,
    val draftJson: String? = null,
    val errorMessage: String? = null,
) {
    fun decodeDraft(json: Json = Json { ignoreUnknownKeys = true }): SnapshotDraft? =
        draftJson?.let { runCatching { json.decodeFromString<SnapshotDraft>(it) }.getOrNull() }
}

/**
 * Local queue storage under filesDir/pending/<jobId>/ for async Quick Pause.
 * Raw media stays strictly on-device until reviewed and saved; cleaned up after save/discard.
 */
class QuickPauseStore(context: Context) {
    private val rootDir = File(context.filesDir, "pending").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun createJob(
        sourcePhotos: List<File>,
        sourceAudio: File?,
        typedNote: String?,
        language: String,
        parentId: String?,
        parentTitle: String?,
        previousState: String?,
    ): PendingQuickPauseJob {
        val jobId = "qp_${UUID.randomUUID().toString().take(8)}"
        val jobDir = jobDir(jobId).apply { mkdirs() }

        val copiedPhotos = sourcePhotos
            .filter { it.exists() && it.length() > 0L }
            .take(3)
            .mapIndexed { idx, src ->
                val dest = File(jobDir, "photo_$idx.jpg")
                src.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        val copiedAudio = sourceAudio?.takeIf { it.exists() && it.length() > 0L }?.let { src ->
            val dest = File(jobDir, "note.m4a")
            src.copyTo(dest, overwrite = true)
            dest.absolutePath
        }

        val job = PendingQuickPauseJob(
            jobId = jobId,
            createdAtMillis = System.currentTimeMillis(),
            status = PendingJobStatus.QUEUED,
            photoPaths = copiedPhotos,
            audioPath = copiedAudio,
            typedNote = typedNote?.trim()?.takeIf { it.isNotEmpty() },
            language = language,
            parentId = parentId,
            parentTitle = parentTitle,
            previousState = previousState,
        )
        saveMeta(job)
        return job
    }

    fun listJobs(): List<PendingQuickPauseJob> =
        rootDir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { readJob(it.name) }
            ?.sortedByDescending { it.createdAtMillis }
            ?: emptyList()

    fun readJob(jobId: String): PendingQuickPauseJob? {
        val meta = File(jobDir(jobId), "meta.json")
        if (!meta.isFile) return null
        return runCatching { json.decodeFromString<PendingQuickPauseJob>(meta.readText()) }.getOrNull()
    }

    fun updateJob(jobId: String, transform: (PendingQuickPauseJob) -> PendingQuickPauseJob): PendingQuickPauseJob? {
        val current = readJob(jobId) ?: return null
        val updated = transform(current)
        saveMeta(updated)
        return updated
    }

    fun deleteJob(jobId: String) {
        jobDir(jobId).deleteRecursively()
    }

    private fun saveMeta(job: PendingQuickPauseJob) {
        val dir = jobDir(job.jobId).apply { mkdirs() }
        File(dir, "meta.json").writeText(json.encodeToString(job))
    }

    private fun jobDir(jobId: String): File =
        File(rootDir, jobId.replace(Regex("[^A-Za-z0-9_-]"), "_"))
}
