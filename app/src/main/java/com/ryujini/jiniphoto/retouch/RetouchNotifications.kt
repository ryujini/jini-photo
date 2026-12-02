package com.ryujini.jiniphoto.retouch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ryujini.jiniphoto.MainActivity
import com.ryujini.jiniphoto.R

/**
 * 백그라운드 보정 알림.
 *
 * - 처리 중 : 진행 중 알림(끌 수 없음) — 다른 앱을 보거나 화면이 꺼져도 계속 돕니다.
 * - 완료    : 누르면 지니포토가 열리고 보정 결과가 바로 올라옵니다.
 */
object RetouchNotifications {

    const val CHANNEL = "retouch_job"
    const val ID_PROGRESS = 4201
    const val ID_DONE = 4202
    const val ID_FAILED = 4203

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.retouch_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.retouch_channel_desc)
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL + "_done",
                context.getString(R.string.retouch_channel_done),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.retouch_channel_done_desc)
                setShowBadge(true)
            }
        )
    }

    fun progress(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.retouch_notif_progress_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .build()

    fun done(context: Context, summary: String, resultPath: String, sourcePath: String): Notification {
        val open = PendingIntent.getActivity(
            context,
            ID_DONE,
            openIntent(context, resultPath, sourcePath),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL + "_done")
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.retouch_notif_done_title))
            .setContentText(summary)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    fun failed(context: Context, message: String): Notification =
        NotificationCompat.Builder(context, CHANNEL + "_done")
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.retouch_notif_failed_title))
            .setContentText(message)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

    /** 알림을 누르면 지니포토가 결과 사진을 바로 올리도록 인텐트를 만듭니다. */
    fun openIntent(context: Context, resultPath: String, sourcePath: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            putExtra(RetouchStore.EXTRA_RESULT, resultPath)
            putExtra(RetouchStore.EXTRA_SOURCE, sourcePath)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun show(context: Context, id: Int, notification: Notification) {
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }
}
