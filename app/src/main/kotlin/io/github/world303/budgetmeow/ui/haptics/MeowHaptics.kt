package io.github.world303.budgetmeow.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** 由 MeowApp 按设置项下发；关掉「触感」后整层静默 */
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/**
 * 统一触感出口。做法照搬 MeloX（MeloX-Third/MeloX-Android，GPL-3.0）的 `meloXHaptic()`：
 *
 * 1. 全部走 Compose 的 `LocalHapticFeedback`，而不是裸 `Vibrator` ——
 *    部分 ROM（如 vivo OriginOS）的系统振动服务对裸 Vibrator API 不响应，
 *    但 View 层的 performHapticFeedback 走了 ROM 兼容层，能正常出震动。
 * 2. `performHapticFeedback` 是 @Composable 读，必须先读出来再进 `remember` 的闭包。
 * 3. 所有调用点都过一个开关，关掉时是完整的静默，不是"变小"。
 *
 * 触感类型的分工（跟 MeloX 一致）：
 * - `KeyboardTap`：数字键、计算器按键这种高频轻点
 * - `SegmentTick`：选中、切换、落到目标
 * - `Confirm`：提交成功、确认动作
 * - `LongPress`：长按进入多选、拖动手柄
 * - `ToggleOn/Off`：开关拨动
 * - `ContextClick`：警告类（校验没过、超限）
 */
class MeowHaptics internal constructor(
    private val perform: (HapticFeedbackType) -> Unit,
    private val enabled: Boolean,
) {
    /** 数字键、计算器按键 */
    fun key() = fire(HapticFeedbackType.KeyboardTap)

    /** 选中 / 切换 / 落点 */
    fun tick() = fire(HapticFeedbackType.SegmentTick)

    /** 提交成功 */
    fun confirm() = fire(HapticFeedbackType.Confirm)

    /** 长按 */
    fun longPress() = fire(HapticFeedbackType.LongPress)

    /** 开关 */
    fun toggle(on: Boolean) = fire(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    /** 校验没过、超限这类"不行"的反馈 */
    fun reject() = fire(HapticFeedbackType.ContextClick)

    private fun fire(type: HapticFeedbackType) {
        if (enabled) perform(type)
    }
}

@Composable
fun rememberHaptics(): MeowHaptics {
    val haptic = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    return remember(haptic, enabled) {
        MeowHaptics(perform = { haptic.performHapticFeedback(it) }, enabled = enabled)
    }
}
