package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.glowScrollOffsetPx
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 页面背景层与材质模糊桥接。主体照抄
 * `.claude/skills/coui-app/references/scaffold.md` 的 CouiBlur.kt 模板；
 * `topBarGlow` / `topBarColor` 是 phase9 在此基础上的补充，还原自
 * `docs/decompiled-phase9/com/hongguo/android/ui/coui/CouiBlurKt.java`。
 * `PanelBlur` 在单独的 PanelBlur.kt 里（模板里它也在本文件，见该文件注释）。
 *
 * 规则：只有录进背景层的东西才能被模糊；不要让一个元素采样录有自己的背景层。
 * 关掉模糊时（`LocalCouiBlurEnabled provides false` 或设备不支持 runtime shader）
 * 各桥接返回 null，COUI 用不透明底色兜底。
 */

/** 是否使用 COUI 17 材质模糊（可接到用户设置上）。 */
val LocalCouiBlurEnabled = staticCompositionLocalOf { true }

/**
 * 录有当前页面的背景层，由 [CouiPageScaffold] / [CouiScreenHost] 提供，
 * 供从该页打开的对话框、底部弹窗和菜单模糊它。
 */
val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** 返回一个录有页面（画在窗口背景色上）的背景层，模糊关掉时返回 null。 */
@Composable
fun rememberPageBackdrop(): LayerBackdrop? {
    if (!LocalCouiBlurEnabled.current || !isRuntimeShaderSupported()) return null
    val background = COUITheme.colorScheme.backgroundWithCard
    return rememberLayerBackdrop(rememberGraphicsLayer()) {
        drawRect(background)
        drawContent()
    }
}

/** The shell samples the active page's existing layer instead of recording it twice. */
internal val LocalPublishNavBackdrop = staticCompositionLocalOf<((LayerBackdrop?) -> Unit)?> { null }

@Composable
internal fun PublishNavBackdrop(backdrop: LayerBackdrop?) {
    val publish = LocalPublishNavBackdrop.current ?: return
    DisposableEffect(publish, backdrop) {
        publish(backdrop)
        onDispose { publish(null) }
    }
}

/**
 * 把背景层桥接到 coui-ui 的 `LocalMaterialBackdrop`（按钮、悬浮栏、FAB、工具栏）。
 * 背景层必须录的是这些元素背后的东西，绝不能是元素自己。
 */
@Composable
fun rememberMaterialBackdropProvider(backdrop: Backdrop?): MaterialBackdropProvider? {
    val active = LocalCouiBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active && backdrop != null) {
            MaterialBackdropProvider { spec, shape ->
                Modifier.couiViewBlur(backdrop = backdrop, style = spec.toViewBlurStyle(), shape = shape)
            }
        } else {
            null
        }
    }
}

/** 把背景层桥接到 coui-ui 的 `LocalPopupMaterialBlur`（下拉菜单、列表弹窗、上下文菜单）。 */
@Composable
fun rememberPopupMaterialBlur(backdrop: Backdrop?): MaterialBlurProvider? {
    val active = LocalCouiBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active && backdrop != null) {
            MaterialBlurProvider { spec, shape ->
                Modifier.couiMaterialBlur(backdrop = backdrop, style = spec.toMaterialBlurStyle(), shape = shape)
            }
        } else {
            null
        }
    }
}

/**
 * 对话框 / 底部弹窗的 COUI 17 模糊面板：把返回的 [PanelBlur.backgroundModifier]
 * 与 [PanelBlur.backgroundColor] 传给组件的 `backgroundModifier` /
 * `backgroundColor`，并置 `materialStroke = blur != null`。
 *
 * @param style 如 `MaterialBlurDefaults::dialog` 或 `MaterialBlurDefaults::bottomSheet`。
 */
@Composable
fun panelBlur(style: (isDark: Boolean) -> MaterialBlurStyle): PanelBlur? {
    val backdrop = LocalPageBackdrop.current
    if (!LocalCouiBlurEnabled.current || backdrop == null || !isRuntimeShaderSupported()) return null
    return PanelBlur(
        backgroundModifier = Modifier.couiMaterialBlur(
            backdrop = backdrop,
            style = style(COUITheme.colorScheme.isDark),
        ),
        backgroundColor = Color.Transparent,
    )
}

/**
 * 顶栏的 COUI 17 光晕（phase9 补充）：有背景层时返回一段画在顶栏里的
 * [TopAppBarGlow] 内容，没有背景层时返回 null（顶栏用实色）。
 */
@Composable
fun topBarGlow(scrollBehavior: ScrollBehavior): (@Composable BoxScope.() -> Unit)? {
    val backdrop = LocalPageBackdrop.current ?: return null
    val colors = COUITheme.colorScheme
    return {
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = scrollBehavior.glowScrollOffsetPx(),
            isDark = colors.isDark,
            baseColor = colors.backgroundWithCard,
            enabled = true,
        )
    }
}

/** 与 [topBarGlow] 相同，但用固定的滚动偏移（不跟随某个 ScrollBehavior）。 */
@Composable
fun topBarGlow(scrollOffsetPx: Float): (@Composable BoxScope.() -> Unit)? {
    val backdrop = LocalPageBackdrop.current ?: return null
    val colors = COUITheme.colorScheme
    return {
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = scrollOffsetPx,
            isDark = colors.isDark,
            baseColor = colors.backgroundWithCard,
            enabled = true,
        )
    }
}

/**
 * 顶栏底色（phase9 补充）：有背景层时透明（让光晕透出来），
 * 没有背景层时用 `backgroundWithCard` 实色。
 */
@Composable
fun topBarColor(): Color =
    if (LocalPageBackdrop.current != null) Color.Transparent
    else COUITheme.colorScheme.backgroundWithCard

private fun MaterialBackdropSpec.toViewBlurStyle(): ViewBlurStyle = ViewBlurStyle(
    blurRadiusPx = blurRadiusPx,
    layer1 = layer1,
    mode1 = mode1,
    layer2 = layer2,
    mode2 = mode2,
)

private fun MaterialBlurSpec.toMaterialBlurStyle(): MaterialBlurStyle = MaterialBlurStyle(
    blurRadiusPx = blurRadiusPx,
    mixColor = mixColor,
    blendColor = blendColor,
    blendMode = when (blendMode) {
        MaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
        MaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
        MaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
        MaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
    },
)
