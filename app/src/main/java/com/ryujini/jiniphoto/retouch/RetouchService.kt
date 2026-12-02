package com.ryujini.jiniphoto.retouch

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.ryujini.jiniphoto.R
import java.io.File

/**
 * 보정을 **백그라운드(포그라운드 서비스)** 에서 처리하는 일꾼.
 *
 * - 다른 앱을 보거나 화면을 잠가도 멈추지 않고, 알림바에 진행 상황을 보여 줍니다.
 * - 고화질(2048px 사본 · 고퀄리티 모델: 얼굴 3명 + 포즈 분할)로 처리합니다.
 * - 끝나면 결과를 `cacheDir/retouch/result.png` 에 저장하고
 *   앱이 보이면 화면에 바로 올리고, 안 보이면 '보정 완료' 알림을 띄웁니다.
 * - 원본은 [RetouchStore.sourceFile] 에 PNG 로 저장해 둔 것을 읽습니다(인텐트로 큰 사진을 넘기지 않음).
 */
class RetouchService : Service() {

    private var thread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        RetouchNotifications.ensureChannel(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sourcePath = intent?.getStringExtra(RetouchStore.EXTRA_SOURCE)
        val settings = RetouchSettings.fromFloatArray(intent?.getFloatArrayExtra(EXTRA_SETTINGS))
        val quality = intent?.getStringExtra(EXTRA_QUALITY)
            ?.let { name -> runCatching { RetouchQuality.valueOf(name) }.getOrNull() }
            ?: RetouchQuality.HQ
        if (intent?.action != ACTION_START || sourcePath.isNullOrBlank() || settings == null) {
            finishQuietly()
            RetouchJobUi.failed(sourcePath.orEmpty(), getString(R.string.retouch_failed_source))
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (running) {
            // 이미 같은 일을 하고 있으면 새로 시작하지 않습니다(포그라운드 알림은 한 번만).
            stopSelf(startId)
            return START_NOT_STICKY
        }
        running = true

        ServiceCompat.startForeground(
            this,
            RetouchNotifications.ID_PROGRESS,
            RetouchNotifications.progress(this, getString(R.string.retouch_notif_prepare)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        RetouchJobUi.running(getString(R.string.working_studio_retouch), sourcePath)

        val worker = Thread { process(sourcePath, settings, quality) }
        worker.name = "retouch-job"
        worker.isDaemon = true
        thread = worker
        worker.start()

        return START_NOT_STICKY
    }

    private fun process(sourcePath: String, settings: RetouchSettings, quality: RetouchQuality) {
        var summary = ""
        try {
            val source = RetouchStore.read(File(sourcePath))
            if (source == null) {
                return fail(sourcePath, getString(R.string.retouch_failed_source))
            }
            val enhancer = StudioPortraitEnhancer(applicationContext)
            var lastNote = 0L
            val result = try {
                enhancer.enhance(
                    source = source,
                    settings = settings,
                    quality = quality,
                    progress = { message ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastNote >= 900L) {
                            lastNote = now
                            RetouchJobUi.running(message, sourcePath)
                            RetouchNotifications.show(
                                this,
                                RetouchNotifications.ID_PROGRESS,
                                RetouchNotifications.progress(this, message)
                            )
                        }
                    },
                    maxDim = maxDimFor(quality)
                )
            } finally {
                runCatching { enhancer.close() }
            }

            if (result.faceCount == 0) {
                return fail(sourcePath, getString(R.string.studio_no_face))
            }
            val file = RetouchStore.resultFile(cacheDir)
            if (!RetouchStore.write(result.bitmap, file)) {
                return fail(sourcePath, getString(R.string.retouch_failed_save))
            }
            RetouchStore.clearOldResults(cacheDir, keep = file)
            summary = when {
                result.cropped -> getString(R.string.retouch_done_id_photo)
                result.bodyAdjusted -> getString(R.string.done_studio_face_body, result.faceCount)
                else -> getString(R.string.done_studio_face, result.faceCount)
            }
            RetouchJobUi.done(sourcePath, file.absolutePath, summary)
            if (!RetouchJobUi.appVisible) {
                RetouchNotifications.show(
                    this,
                    RetouchNotifications.ID_DONE,
                    RetouchNotifications.done(this, summary, file.absolutePath, sourcePath)
                )
            }
        } catch (t: Throwable) {
            fail(sourcePath, t.message ?: getString(R.string.error_on_device))
        } finally {
            finish()
        }
    }

    private fun fail(sourcePath: String, message: String) {
        RetouchJobUi.failed(sourcePath, message)
        if (!RetouchJobUi.appVisible) {
            RetouchNotifications.show(
                this,
                RetouchNotifications.ID_FAILED,
                RetouchNotifications.failed(this, message)
            )
        }
    }

    /** 잘못된 요청에서도 startForeground 를 한 번은 불러야 앱이 죽지 않습니다. */
    private fun finishQuietly() {
        ServiceCompat.startForeground(
            this,
            RetouchNotifications.ID_PROGRESS,
            RetouchNotifications.progress(this, getString(R.string.retouch_notif_prepare)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun finish() {
        RetouchNotifications.cancel(this, RetouchNotifications.ID_PROGRESS)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        running = false
        thread = null
        stopSelf()
    }

    override fun onDestroy() {
        // 처리 스레드는 도중에 끊지 않습니다. (끊으면 결과 파일이 반쯤 쓰일 수 있습니다.)
        thread = null
        running = false
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "com.ryujini.jiniphoto.retouch.action.START"
        private const val EXTRA_SETTINGS = "settings"
        private const val EXTRA_QUALITY = "quality"

        /** 백그라운드 보정은 화질 위주로: 고퀄리티일 때 처리용 사본의 긴 변. */
        const val BACKGROUND_MAX_DIM = 2048

        /** 품질별 처리용 사본 크기 — 고퀄리티는 2048px 로 더 크게(화질 위주), 빠른 보정은 1280px. */
        fun maxDimFor(quality: RetouchQuality): Int =
            if (quality.isHighQuality) BACKGROUND_MAX_DIM else quality.workMaxDim

        @Volatile
        private var running = false

        fun isRunning(): Boolean = running

        fun startIntent(
            context: Context,
            sourcePath: String,
            settings: RetouchSettings,
            quality: RetouchQuality
        ): Intent = Intent(context, RetouchService::class.java).apply {
            action = ACTION_START
            putExtra(RetouchStore.EXTRA_SOURCE, sourcePath)
            putExtra(EXTRA_SETTINGS, settings.toFloatArray())
            putExtra(EXTRA_QUALITY, quality.name)
        }
    }
}
