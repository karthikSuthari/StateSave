package com.statesave.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.statesave.app.BuildConfig
import com.statesave.app.MainActivity
import com.statesave.app.data.AnalyzeClient
import com.statesave.app.data.LocalKeyStore
import com.statesave.app.data.LocalSnapshotStore
import com.statesave.app.data.SnapshotRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.File
import java.io.IOException

class QuickPauseWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val store = QuickPauseStore(applicationContext)
        val job = store.readJob(jobId) ?: return Result.failure()

        store.updateJob(jobId) { it.copy(status = PendingJobStatus.ANALYZING, errorMessage = null) }

        val localStore = LocalSnapshotStore(applicationContext)
        val localKeyStore = LocalKeyStore(applicationContext)
        val analyzeClient = AnalyzeClient(
            json = json,
            initialBaseUrl = localStore.getApiBaseUrl(BuildConfig.API_BASE_URL),
            localKeyStore = localKeyStore,
        )
        val repository = SnapshotRepository()

        return try {
            val hasUserKey = localKeyStore.hasApiKey()
            val idToken = if (hasUserKey) "" else repository.getIdToken(forceRefresh = false)
            val photos = job.photoPaths.map { File(it) }.filter { it.exists() }
            if (photos.isEmpty()) {
                store.updateJob(jobId) {
                    it.copy(status = PendingJobStatus.FAILED, errorMessage = "Queued photo file missing.")
                }
                return Result.failure()
            }

            val draft = analyzeClient.analyzeCapture(
                idToken = idToken,
                photoFiles = photos,
                photoMime = "image/jpeg",
                audioFile = job.audioPath?.let { File(it) },
                audioMime = "audio/m4a",
                typedNote = job.typedNote,
                previousState = job.previousState,
                language = job.language,
            )

            store.updateJob(jobId) {
                it.copy(
                    status = PendingJobStatus.READY,
                    draftJson = json.encodeToString(draft),
                    errorMessage = null,
                )
            }
            postDraftReadyNotification(jobId, draft.title)
            Result.success()
        } catch (e: Exception) {
            val isTransient = e is IOException ||
                (e is HttpException && (e.code() == 429 || e.code() >= 500 || e.code() == 401))
            if (isTransient && runAttemptCount < 2) {
                store.updateJob(jobId) {
                    it.copy(status = PendingJobStatus.QUEUED, errorMessage = "Retrying in background…")
                }
                Result.retry()
            } else {
                val msg = analyzeClient.friendlyErrorMessage(e)
                store.updateJob(jobId) {
                    it.copy(status = PendingJobStatus.FAILED, errorMessage = msg)
                }
                Result.failure()
            }
        }
    }

    private fun postDraftReadyNotification(jobId: String, draftTitle: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureNotificationChannel(nm, CHANNEL_ID, "StateSave Drafts & Reminders")

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_PENDING_DRAFT
            putExtra(MainActivity.EXTRA_PENDING_JOB_ID, jobId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            jobId.hashCode(),
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Draft ready to review")
            .setContentText(draftTitle)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(jobId.hashCode(), notification)
    }

    companion object {
        const val KEY_JOB_ID = "pending_job_id"
        const val CHANNEL_ID = "statesave_updates"

        fun ensureNotificationChannel(nm: NotificationManager, id: String, name: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
        }
    }
}
