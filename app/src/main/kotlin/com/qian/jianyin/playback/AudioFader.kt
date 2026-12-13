package com.qian.jianyin.playback

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 渐变曲线。
 *
 * 参考 MeloX 的 AutoMix 包络（EqualPower / Smooth / Linear）：
 * 交叉淡化里两条音轨的增益是 cos / sin 关系，单条音轨的淡入淡出只取其中一支，
 * 所以这里用能量（功率）线性插值实现等功率曲线，中点固定落在 -3dB。
 */
enum class FadeCurve {
    /** 等响度：能量线性过渡，听起来是匀速变轻/变响（默认）。 */
    EqualPower,

    /** 平滑插值：smoothstep 时间映射，首尾更柔和。 */
    Smooth,

    /** 线性：音量幅度线性变化。 */
    Linear,
}

/**
 * 播放音量包络。
 *
 * 和之前"每 50ms 乘一次系数"的实现相比，这里的几个关键差别：
 *
 * 1. 进度按真实经过时间（[SystemClock.elapsedRealtime]）算，协程调度抖动只影响
 *    刷新密度，不影响渐变总时长，也不会累积漂移。
 * 2. 包络值由曲线函数给出，而不是从 [currentGain] 线性递减；听感上是等响度变化。
 * 3. 记住 [baseGain]（播放器基准音量）。音频焦点的 ducking 只改状态，
 *    不再直接写 `player.volume` 打断正在进行的渐变。
 * 4. 任何时刻被打断都从当前实际音量续做：快速点播放/暂停不会跳变、不会爆音，
 *    也不会把音量永久卡在 0。
 */
class AudioFader(
    private val scope: CoroutineScope,
    private val setGain: (Float) -> Unit,
) {

    companion object {
        /** 包络刷新周期：60Hz 附近，比 MeloX 的 20ms 更细。 */
        private const val FRAME_MS = 16L

        /** 焦点被其他应用临时占用时的压低系数（约 -18dB）。 */
        const val DUCK_FACTOR = 0.125f

        private const val SILENT_EPSILON = 0.001f
        private const val TARGET_EPSILON = 0.001f
    }

    @Volatile
    private var baseGain: Float = 1f

    @Volatile
    private var ducked: Boolean = false

    @Volatile
    private var gain: Float = 1f

    @Volatile
    private var fading: Boolean = false

    private var job: Job? = null

    /** 当前渐变的目标值，用于合并重复请求。 */
    @Volatile
    private var activeTarget: Float? = null

    /** 包络代号：只有最新一次渐变的收尾允许回写状态。 */
    private var envelopeToken: Long = 0L

    /** 挂起的结束回调，重复请求时用最新意图覆盖旧的。 */
    private var pendingCompletion: (() -> Unit)? = null

    /** 实际写入播放器的当前音量。 */
    val currentGain: Float get() = gain

    /** 是否已经接近静音（用于判断切歌后要不要重新起淡入）。 */
    val isSilent: Boolean get() = gain <= SILENT_EPSILON

    val isFading: Boolean get() = fading

    /** 是否正在淡出（用于把"暂停尚未落定"和"真在播放"区分开）。 */
    val isFadingOut: Boolean get() = fading && (activeTarget ?: 1f) < TARGET_EPSILON

    /** 当前应有的目标音量：基准音量 ×（是否被 duck）。 */
    fun targetGain(): Float =
        (baseGain * if (ducked) DUCK_FACTOR else 1f).coerceIn(0f, 1f)

    /** 立即回到基准音量并停止包络。关闭淡入淡出时使用。 */
    fun snapToBase() {
        cancelEnvelope()
        gain = targetGain()
        setGain(gain)
    }

    /**
     * 立即静音并停止包络。
     *
     * 起播前调用，让 [fadeIn] 从真正的 0 开始；也避免旧音量的残余直接漏出来。
     */
    fun snapToSilence() {
        cancelEnvelope()
        gain = 0f
        setGain(0f)
    }

    /**
     * 更新基准音量（外接设备重连、用户音量策略变化等）。
     * 包络运行中只记录，不打断渐变。
     */
    fun setBaseGain(value: Float) {
        baseGain = value.coerceIn(0f, 1f)
        if (!fading) {
            gain = targetGain()
            setGain(gain)
        }
    }

    /**
     * 音频焦点被临时占用时压低音量 / 恢复。
     *
     * 走平滑包络而不是直接赋值，避免焦点频繁变化时音量台阶。
     */
    fun setDucked(value: Boolean, animateMs: Long = 250L) {
        if (ducked == value) return
        ducked = value
        fadeTo(targetGain(), animateMs, FadeCurve.Smooth)
    }

    /** 淡入到基准音量。 */
    fun fadeIn(durationMs: Long, curve: FadeCurve = FadeCurve.EqualPower) {
        fadeTo(targetGain(), durationMs, curve)
    }

    /** 淡出到静音，结束后回调（暂停、切歌等动作放在回调里）。 */
    fun fadeOut(
        durationMs: Long,
        curve: FadeCurve = FadeCurve.EqualPower,
        onComplete: (() -> Unit)? = null,
    ) {
        fadeTo(0f, durationMs, curve, onComplete)
    }

    /**
     * 从当前音量渐变到 [targetGain]。
     *
     * 目标相同且包络正在跑时直接返回，避免 `play()` 与状态回调各触发一次时
     * 把渐变时长反复重置。
     */
    fun fadeTo(
        targetGain: Float,
        durationMs: Long,
        curve: FadeCurve = FadeCurve.EqualPower,
        onComplete: (() -> Unit)? = null,
    ) {
        val dest = targetGain.coerceIn(0f, 1f)
        // 同向渐变已经在跑：不重置时长，但把结束回调换成最新的意图
        // （例如连点两次切歌，只应该执行最后一次）
        if (fading && activeTarget?.let { abs(it - dest) < TARGET_EPSILON } == true) {
            if (onComplete != null) pendingCompletion = onComplete
            return
        }

        cancelEnvelope()

        val start = gain.coerceIn(0f, 1f)
        if (durationMs <= 0L || abs(start - dest) < 1e-4f) {
            gain = dest
            setGain(dest)
            onComplete?.invoke()
            return
        }

        val token = ++envelopeToken
        fading = true
        activeTarget = dest
        pendingCompletion = onComplete
        job = scope.launch {
            try {
                val began = SystemClock.elapsedRealtime()
                while (true) {
                    val elapsed = SystemClock.elapsedRealtime() - began
                    val progress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val value = envelope(start, dest, progress, curve)
                    gain = value
                    setGain(value)
                    if (progress >= 1f) break
                    delay(minOf(FRAME_MS, (durationMs - elapsed).coerceAtLeast(1L)))
                }
                gain = dest
                setGain(dest)
            } finally {
                // 只有最新一代包络能回写状态；被取消的旧包络不能清掉新包络的标记
                if (envelopeToken == token) {
                    fading = false
                    activeTarget = null
                }
            }
            // 取消时不会走到这里，挂起的暂停/切歌动作也不会误触发
            val completion = pendingCompletion
            pendingCompletion = null
            completion?.invoke()
        }
    }

    /** 停止包络但保留当前音量。 */
    fun cancelEnvelope() {
        envelopeToken++
        job?.cancel()
        job = null
        fading = false
        activeTarget = null
        pendingCompletion = null
    }

    fun release() {
        cancelEnvelope()
    }

    /**
     * 包络计算：把进度映射成增益。
     *
     * - EqualPower 用能量插值（等功率），任意起止音量下都单调且不过冲；
     *   起止为 0/1 时等价于 sin / cos 曲线，中点 -3dB。
     * - Smooth / Linear 只差在时间映射：smoothstep 与原始进度。
     */
    private fun envelope(from: Float, to: Float, progress: Float, curve: FadeCurve): Float {
        val p = progress.coerceIn(0f, 1f).toDouble()
        val shaped = when (curve) {
            FadeCurve.Linear -> p
            FadeCurve.Smooth, FadeCurve.EqualPower -> p * p * (3.0 - 2.0 * p)
        }
        return when (curve) {
            FadeCurve.EqualPower -> {
                val f = from.toDouble()
                val t = to.toDouble()
                sqrt(f * f * (1.0 - shaped) + t * t * shaped).toFloat()
            }
            else -> (from + (to - from) * shaped).toFloat()
        }
    }
}
