package com.ryujini.jiniphoto.retouch

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 백그라운드 보정 진행 상태. 서비스와 화면이 같은 프로세스에서 함께 봅니다.
 *
 * - [Phase.RUNNING] : 다른 앱을 보거나 화면이 잠겨도 계속 처리 중
 * - [Phase.DONE]    : 결과 파일이 준비됨. 화면이 보이면 바로 결과를 올리고, 아니면 알림으로 알립니다.
 */
object RetouchJobUi {

    enum class Phase { IDLE, RUNNING, DONE, FAILED }

    data class State(
        val phase: Phase = Phase.IDLE,
        val message: String = "",
        /** 처리한 원본 사진 파일(어떤 사진의 결과인지 구분) */
        val sourcePath: String = "",
        /** 결과 사진 파일 */
        val resultPath: String? = null,
        /** 결과 요약(얼굴 2곳 등) */
        val summary: String = "",
        val error: String? = null
    ) {
        val running: Boolean get() = phase == Phase.RUNNING
    }

    @Volatile
    var state: State = State()
        private set

    /** 지금 앱 화면이 보이는지. 서비스가 알림을 띄울지 결정할 때 봅니다. */
    @Volatile
    var appVisible: Boolean = false

    private val listeners = CopyOnWriteArrayList<(State) -> Unit>()

    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun addListener(listener: (State) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (State) -> Unit) {
        listeners.remove(listener)
    }

    fun running(message: String, sourcePath: String) {
        publish(State(Phase.RUNNING, message, sourcePath))
    }

    fun done(sourcePath: String, resultPath: String, summary: String) {
        publish(State(Phase.DONE, summary, sourcePath, resultPath, summary))
    }

    fun failed(sourcePath: String, message: String) {
        publish(State(Phase.FAILED, message, sourcePath, error = message))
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
