package com.ryujini.jiniphoto

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ryujini.jiniphoto.update.InstallPromptActivity
import com.ryujini.jiniphoto.update.UpdateNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * 업데이트 알림(Robolectric).
 *
 * - 내려받는 동안 알림바에 진행률이 보입니다.
 * - 다 받은 알림을 누르면 곧바로 설치 화면(InstallPromptActivity)으로 이어집니다.
 *   (DownloadManager 기본 알림처럼 '내 파일'로 보내지 않습니다.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateNotificationsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `완료 알림을 누르면 설치 화면으로 이어진다`() {
        val file = File(context.cacheDir, "updates/jini-photo-v9.9.9.apk")
        val notification = UpdateNotifications.ready(context, "9.9.9", file)

        assertEquals(UpdateNotifications.CHANNEL_READY, notification.channelId)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)

        val saved = shadowOf(notification.contentIntent).savedIntent
        assertEquals(InstallPromptActivity::class.java.name, saved.component?.className)
        assertEquals(file.absolutePath, saved.getStringExtra("apk_path"))

        val action = notification.actions?.firstOrNull()
        assertNotNull(action)
        val fromAction = shadowOf(action!!.actionIntent).savedIntent
        assertEquals(InstallPromptActivity::class.java.name, fromAction.component?.className)
    }

    @Test
    fun `진행률 알림은 퍼센트를 보여 준다`() {
        val notification = UpdateNotifications.progress(context, "9.9.9", 42)

        assertEquals(UpdateNotifications.CHANNEL_PROGRESS, notification.channelId)
        assertEquals(42, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test
    fun `진행률을 모르면 준비 중으로 보여 준다`() {
        val notification = UpdateNotifications.progress(context, "9.9.9", -1)

        assertTrue(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test
    fun `알림 채널 두 개를 만든다`() {
        UpdateNotifications.ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java)

        assertNotNull(manager.getNotificationChannel(UpdateNotifications.CHANNEL_PROGRESS))
        assertNotNull(manager.getNotificationChannel(UpdateNotifications.CHANNEL_READY))
    }
}
