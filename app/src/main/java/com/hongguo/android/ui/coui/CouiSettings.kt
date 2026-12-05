package com.hongguo.android.ui.coui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic

/**
 * 还原自 phase9 反编译：docs/decompiled-phase9/com/hongguo/android/ui/coui/CouiSettingsKt.java
 * （原编译自 CouiSettings.kt）。
 *
 * 滚动到头时的触觉反馈开关，默认开启。Discovery / My / Rank / Detail /
 * Library / MainActivity 在 phase9 里都引用了它。
 *
 * 签名已核对（COUI 2.1.0 AAR，见 /tmp/coui-verify-2.1.0.md §1d）：
 * `fun Modifier.scrollEndHaptic(hapticFeedbackType: HapticFeedbackType? = null)`，
 * 无参调用即 COUI 默认的滚动到头振动。
 */
val LocalScrollEndHapticEnabled = staticCompositionLocalOf { true }

/** 开启时给 Modifier 加上 COUI 的滚动到头触觉反馈，否则原样返回。 */
@Composable
fun Modifier.couiScrollEndHaptic(): Modifier =
    if (LocalScrollEndHapticEnabled.current) scrollEndHaptic() else this
