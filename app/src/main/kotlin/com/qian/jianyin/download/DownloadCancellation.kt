package com.qian.jianyin

import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Call

/** 下载取消信号：代际号变化即视为取消，当前网络请求会被立即 cancel。 */
object DownloadCancellation {
    private val generation = AtomicInteger(0)

    @Volatile
    private var activeCall: Call? = null

    fun begin(): Int {
        activeCall?.cancel()
        activeCall = null
        return generation.incrementAndGet()
    }

    fun cancel() {
        generation.incrementAndGet()
        activeCall?.cancel()
        activeCall = null
    }

    fun currentToken(): Int = generation.get()

    fun isCancelled(token: Int): Boolean = token != generation.get()

    fun throwIfCancelled(token: Int) {
        if (isCancelled(token)) throw DownloadCancelledException()
    }

    fun attach(call: Call, token: Int) {
        activeCall = call
        if (isCancelled(token)) {
            call.cancel()
            activeCall = null
            throw DownloadCancelledException()
        }
    }

    fun detach(call: Call) {
        if (activeCall === call) activeCall = null
    }
}

class DownloadCancelledException : Exception("下载已取消")
