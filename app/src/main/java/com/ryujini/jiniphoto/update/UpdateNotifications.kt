package com.ryujini.jiniphoto.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ryujini.jiniphoto.R
import java.io.File

/**
 * 업데이트 알림. 알림바 진행률과 '설치 준비 완료' 알림을 만듭니다.
 *
 * 완료 알림의 탭/버튼은 [InstallPromptActivity] 로 이어지고, 그 화면이 곧바로 안드로이드 패키지
 * 설치 화면을 엽니다. (DownloadManager 기본 알림처럼 '내 파일'로 보내지 않습니다.)
 */
object UpdateNotifications {

    const val CHANNEL_PROGRESS = "update_download"
    const val CHANNEL_READY = "update_ready"
    const val ID_PROGRESS = 4101
    const val ID_READY = 4102
    const val ID_FAILED = 4103

    /** 앱이 시작할 때 한 번, 그리고 서비스가 시작할 때 한 번 부릅니다(같은 채널은 덮어써도 안전). */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                context.getString(R.string.update_channel_progress),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.update_channel_progress_desc)
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_READY,
                context.getString(R.string.update_channel_ready),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.update_channel_ready_desc)
                setShowBadge(true)
            }
        )
    }

    /** 진행률 알림(알림바 막대 + 퍼센트). percent 가 0보다 작으면 '준비 중'으로 표시합니다. */
    fun progress(context: Context, version: String, percent: Int): Notification {
        val known = percent >= 0
        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.update_notif_progress_title, version))
            .setContentText(
                if (known) {
                    context.getString(R.string.update_notif_progress_text, percent)
                } else {
                    context.getString(R.string.update_notif_progress_prepare)
                }
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, percent.coerceAtLeast(0), !known)
            .build()
    }

    /** 다 받았을 때: 누르면(또는 '지금 설치'를 누르면) 바로 설치 화면이 열립니다. */
    fun ready(context: Context, version: String, file: File): Notification {
        val open = PendingIntent.getActivity(
            context,
            ID_READY,
            InstallPromptActivity.intent(context, file),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_READY)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.update_notif_ready_title, version))
            .setContentText(context.getString(R.string.update_notif_ready_text))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.update_notif_ready_action), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()
    }

    fun failed(context: Context, message: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_READY)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(context.getString(R.string.update_notif_failed_title))
            .setContentText(message)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

    /** Android 13+ 에서 알림을 허용하지 않았으면 조용히 넘어갑니다. */
    fun show(context: Context, id: Int, notification: Notification) {
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }
}
