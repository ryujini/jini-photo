package com.ryujini.jiniphoto.update

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.ryujini.jiniphoto.engine.net.NetworkSettings

/**
 * 새 버전 APK 를 앱 전용 저장소(`cacheDir/updates/`)에 내려받는 포그라운드 서비스(dataSync).
 *
 * - 다른 앱으로 옮겨 가거나 화면이 꺼져도 멈추지 않고, 알림바에 진행률을 보여 줍니다.
 * - 다 받으면 앱이 보이지 않을 때 '설치 준비 완료' 알림을 띄웁니다.
 *   그 알림을 누르면 [InstallPromptActivity] 가 곧바로 안드로이드 패키지 설치 화면을 엽니다.
 * - 앱이 보이는 상태면 화면(설정·시작 알림창)이 [UpdateDownloadUi] 로 결과를 받아 직접 처리합니다.
 */
class UpdateDownloadService : Service() {

    private var thread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        UpdateNotifications.ensureChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val version = intent?.getStringExtra(EXTRA_VERSION)
        if (intent?.action != ACTION_START || url.isNullOrBlank() || version.isNullOrBlank()) {
            finishQuietly(version)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // 같은 버전을 두 번 내려받지 않습니다.
        if (running) {
            finishQuietly(version)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // '외부 인터넷 연결 허용'이 꺼져 있으면 내려받지 않습니다.
        if (!NetworkSettings.isAllowed(this)) {
            finishQuietly(version)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        cancelRequested = false
        running = true

        val expected = intent.getLongExtra(EXTRA_SIZE, 0L)
        val autoInstall = intent.getBooleanExtra(EXTRA_AUTO_INSTALL, false)

        ServiceCompat.startForeground(
            this,
            UpdateNotifications.ID_PROGRESS,
            UpdateNotifications.progress(this, version, -1),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        UpdateDownloadUi.downloading(version, 0L, expected, autoInstall)

        val worker = Thread {
            var lastUi = 0L
            var lastNote = 0L
            val outcome = UpdateApkDownloader().download(url, cacheDir, version, expected) { done, total ->
                if (cancelRequested) throw java.util.concurrent.CancellationException("중지")
                val now = SystemClock.elapsedRealtime()
                val whole = total > 0L && done >= total
                if (whole || now - lastUi >= 500L) {
                    lastUi = now
                    UpdateDownloadUi.downloading(version, done, total, autoInstall)
                }
                if (whole || now - lastNote >= 800L) {
                    lastNote = now
                    UpdateNotifications.show(
                        this@UpdateDownloadService,
                        UpdateNotifications.ID_PROGRESS,
                        UpdateNotifications.progress(
                            this@UpdateDownloadService,
                            version,
                            UpdateApkFiles.percent(done, total)
                        )
                    )
                }
            }
            finish(version, autoInstall, outcome)
        }
        worker.name = "update-download"
        worker.isDaemon = true
        thread = worker
        worker.start()

        return START_NOT_STICKY
    }

    /**
     * 아무 일 없이 끝낼 때도 포그라운드 알림을 한 번 부렀다가 내립니다.
     * `startForegroundService` 로 시작된 경우 5초 안에 `startForeground` 를 부르지 않으면
     * 시스템이 앱을 죽이기 때문입니다.
     */
    private fun finishQuietly(version: String?) {
        ServiceCompat.startForeground(
            this,
            UpdateNotifications.ID_PROGRESS,
            UpdateNotifications.progress(this, version.orEmpty(), -1),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun finish(version: String, autoInstall: Boolean, outcome: UpdateApkDownloader.Outcome) {
        if (cancelRequested) {
            // 사용자가 '외부 인터넷 연결'을 끄거나 중간에 멈춘 경우: 조용히 정리합니다.
            cancelRequested = false
            UpdateNotifications.cancel(this, UpdateNotifications.ID_PROGRESS)
            UpdateDownloadUi.idle()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            running = false
            thread = null
            stopSelf()
            return
        }
        UpdateNotifications.cancel(this, UpdateNotifications.ID_PROGRESS)
        when (outcome) {
            is UpdateApkDownloader.Outcome.Ready -> {
                UpdateDownloadUi.ready(version, outcome.file.length(), autoInstall)
                // 화면이 보이면 앱 안 알림창으로 알리고, 안 보일 때만 알림바에 띄웁니다.
                if (!UpdateDownloadUi.appVisible) {
                    UpdateNotifications.show(
                        this,
                        UpdateNotifications.ID_READY,
                        UpdateNotifications.ready(this, version, outcome.file)
                    )
                }
            }

            is UpdateApkDownloader.Outcome.Failed -> {
                UpdateDownloadUi.failed(version, outcome.message, autoInstall)
                UpdateNotifications.show(
                    this,
                    UpdateNotifications.ID_FAILED,
                    UpdateNotifications.failed(this, outcome.message)
                )
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        running = false
        thread = null
        stopSelf()
    }

    override fun onDestroy() {
        // 내려받기 스레드는 도중에 끊지 않습니다. (끊으면 .part 가 두 번 겹쳐 쓰일 수 있습니다.)
        thread = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "com.ryujini.jiniphoto.update.action.START"
        private const val EXTRA_URL = "url"
        private const val EXTRA_VERSION = "version"
        private const val EXTRA_SIZE = "size"
        private const val EXTRA_AUTO_INSTALL = "auto_install"

        @Volatile
        private var running = false

        /** 사용자가 외부 인터넷 연결을 끄면 진행 중인 내려받기를 중단합니다. */
        @Volatile
        private var cancelRequested = false

        fun isRunning(): Boolean = running

        fun cancel(context: Context) {
            cancelRequested = true
            runCatching { context.stopService(Intent(context, UpdateDownloadService::class.java)) }
        }

        fun startIntent(
            context: Context,
            url: String,
            version: String,
            size: Long,
            autoInstall: Boolean
        ): Intent = Intent(context, UpdateDownloadService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_VERSION, version)
            putExtra(EXTRA_SIZE, size)
            putExtra(EXTRA_AUTO_INSTALL, autoInstall)
        }
    }
}
