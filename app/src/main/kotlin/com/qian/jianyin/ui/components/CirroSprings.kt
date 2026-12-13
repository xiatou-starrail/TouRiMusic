package com.qian.jianyin.ui.components

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.PI

/**
 * Cirro 的弹簧 token（移植自 com.nevoit.material.theme.tokens.Springs）。
 * 传入的是“感知时长”：弹簧刚度由 (2π / 时长)² 反推，bounce 换算成阻尼比，
 * 所以 375ms 的手感更接近曲线而不是真的线性跑满 375ms。
 */
object CirroSprings {

    /** 无回弹的长弧线，页面进出、缩放都用它。 */
    fun <T> smooth(
        durationMillis: Int = 500,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = cirroSpring(durationMillis, extraBounce, visibilityThreshold)

    /** 轻微回弹，列表重排、按压这类短反馈。 */
    fun <T> crisp(
        durationMillis: Int = 300,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = cirroSpring(durationMillis, 0.1 + extraBounce, visibilityThreshold)

    /** 明显一点的快回弹。 */
    fun <T> snappy(
        durationMillis: Int = 500,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = cirroSpring(durationMillis, 0.15 + extraBounce, visibilityThreshold)

    /** 大回弹，只给“弹出来”这种动作。 */
    fun <T> bouncy(
        durationMillis: Int = 500,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = cirroSpring(durationMillis, 0.3 + extraBounce, visibilityThreshold)
}

/**
 * 由时长与回弹量换算出 Compose 的 SpringSpec。
 * @param durationMillis 期望的稳定时长（ms）
 * @param bounce 0 为临界阻尼，越大回弹越明显，负值表示过阻尼
 * @param visibilityThreshold 收敛阈值，进度类动画要传 1f/像素宽度 才能走完最后一点位移
 */
fun <T> cirroSpring(
    durationMillis: Int = 500,
    bounce: Double = 0.0,
    visibilityThreshold: T? = null
): SpringSpec<T> {
    require(durationMillis > 0) { "durationMillis must be positive" }

    val safeBounce = bounce.coerceIn(-0.99999, 1.0)
    val duration = durationMillis / 1000.0
    val omega = 2.0 * PI / duration
    val stiffness = (omega * omega).toFloat()
    val dampingRatio = if (safeBounce >= 0) {
        (1.0 - safeBounce).toFloat()
    } else {
        (1.0 / (1.0 + safeBounce)).toFloat()
    }

    return spring(
        dampingRatio = dampingRatio,
        stiffness = stiffness,
        visibilityThreshold = visibilityThreshold
    )
}
