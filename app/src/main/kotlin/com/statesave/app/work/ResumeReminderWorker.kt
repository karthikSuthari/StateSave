package com.statesave.app.work

import android.Manifest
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
import com.statesave.app.MainActivity

class ResumeReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val snapshotId = inputData.getString(KEY_SNAPSHOT_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Paused task"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return Result.success()
        QuickPauseWorker.ensureNotificationChannel(nm, QuickPauseWorker.CHANNEL_ID, "StateSave Drafts & Reminders")

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_SNAPSHOT
            putExtra(MainActivity.EXTRA_SNAPSHOT_ID, snapshotId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            snapshotId.hashCode() + 99,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(applicationContext, QuickPauseWorker.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Ready to resume?")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(snapshotId.hashCode() + 99, notification)
        return Result.success()
    }

    companion object {
        const val KEY_SNAPSHOT_ID = "reminder_snapshot_id"
        const val KEY_TITLE = "reminder_title"
    }
}
