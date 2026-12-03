package com.ryujini.jiniphoto.retouch

/**
 * 미리보기 요청 합치기.
 *
 * 슬라이더를 빠르게 움직이면 계산 요청이 수십 번 생깁니다. 그때마다 계산하지 않고
 * **가장 최근 값 하나만** 남기고, 이미 돌고 있는 계산이 끝나면 그 최신 값으로 다시 돌립니다.
 * 계산이 끝났을 때 그 사이 값이 또 바뀌었으면 그 결과는 버립니다([isCurrent]).
 *
 * 화면·스레드에 기대지 않는 순수 계산이라 단위 테스트로 확인합니다.
 */
class PreviewGate {

    /** 미리보기 한 번에 계산할 값. */
    data class Job(
        val settings: RetouchSettings,
        /** true = 고해상도(손을 뗀 뒤), false = 빠른 미리보기(끄는 동안) */
        val full: Boolean,
        val id: Long
    )

    private var nextId = 0L
    private var currentId = -1L
    private var pending: Job? = null
    private var busy = false

    /** 새 요청. 계산 중이면 기다리던 값을 최신 값으로 덮어씁니다. */
    @Synchronized
    fun offer(settings: RetouchSettings, full: Boolean): Job {
        val job = Job(settings, full, ++nextId)
        currentId = job.id
        pending = job
        return job
    }

    /** 일꾼을 새로 띄울 수 있는지. 이미 돌고 있으면 false. */
    @Synchronized
    fun begin(): Boolean {
        if (busy) return false
        busy = true
        return true
    }

    /** 다음에 계산할 값(가장 최근 것). 없으면 null. */
    @Synchronized
    fun take(): Job? {
        val job = pending
        pending = null
        return job
    }

    /** 이 결과를 화면에 올려도 되는지 — 그 사이 값이 또 바뀌지 않았는지. */
    @Synchronized
    fun isCurrent(job: Job): Boolean = job.id == currentId

    @Synchronized
    fun hasPending(): Boolean = pending != null

    /** 지금 계산 중이거나 기다리는 값이 있는지. */
    @Synchronized
    fun isWorking(): Boolean = busy || pending != null

    @Synchronized
    fun finish() {
        busy = false
    }
}
