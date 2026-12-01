package com.ryujini.jiniphoto.update

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 업데이트 내려받기 진행 상태. 내려받기 서비스와 화면(설정·시작 알림창)이 같은 프로세스에서 함께 봅니다.
 *
 * - 진행률·완료·실패를 [State] 로 알리고, 화면은 [addListener] 로 받아 UI 를 갱신합니다.
 * - [appVisible] 은 지금 지니포토 화면이 보이는지입니다. 앱이 보일 때는 앱 안 알림창으로,
 *   안 보일 때는 알림바로 알리기 위해 서비스가 확인합니다.
 */
object UpdateDownloadUi {

    enum class Phase { IDLE, DOWNLOADING, READY, FAILED }

    data class State(
        val version: String = "",
        val phase: Phase = Phase.IDLE,
        val downloaded: Long = 0L,
        val total: Long = 0L,
        /** 사용자가 직접 '업데이트'를 눌러 시작한 받기인지. 끝나면 묻지 않고 바로 설치 화면을 엽니다. */
        val autoInstall: Boolean = false,
        val message: String? = null,
    ) {
        val percent: Int get() = UpdateApkFiles.percent(downloaded, total)
        val isDownloading: Boolean get() = phase == Phase.DOWNLOADING
    }

    @Volatile
    var state: State = State()
        private set

    @Volatile
    var appVisible: Boolean = false

    private val listeners = CopyOnWriteArrayList<(State) -> Unit>()

    // Looper 는 실제로 알릴 때만 씁니다(단위 테스트에서 객체만 읽을 수 있게 lazy).
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun addListener(listener: (State) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (State) -> Unit) {
        listeners.remove(listener)
    }

    fun downloading(version: String, downloaded: Long, total: Long, autoInstall: Boolean) {
        publish(State(version, Phase.DOWNLOADING, downloaded, total, autoInstall))
    }

    fun ready(version: String, total: Long, autoInstall: Boolean) {
        publish(State(version, Phase.READY, total, total, autoInstall))
    }

    fun failed(version: String, message: String, autoInstall: Boolean) {
        publish(State(version, Phase.FAILED, 0L, 0L, autoInstall, message))
    }

    fun idle() {
        publish(State())
    }

    private fun publish(next: State) {
        state = next
        if (listeners.isEmpty()) return
        main.post {
            listeners.toList().forEach { listener -> runCatching { listener(next) } }
        }
    }
}
