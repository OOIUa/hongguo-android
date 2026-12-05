package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur

/**
 * phase9 里真正活着的页面骨架（还原自
 * `docs/decompiled-phase9/com/hongguo/android/ui/coui/CouiScreenHostKt.java`）。
 * Discovery（首页/分类）、My、Rank、Detail、Library、Search、PlayHistory
 * 共 7 个屏幕在 phase9 里都用它，比 [CouiPageScaffold] 更轻：不带收缩顶栏，
 * 顶栏由调用者自己传进来。
 *
 * 行为：录一张页面背景层（[rememberPageBackdrop]），顶栏和底栏拿到
 * `LocalMaterialBackdrop`（可以模糊页面），内容区录进背景层、拿到
 * `LocalPopupMaterialBlur`；内容区里的 `LocalMaterialBackdrop` 被显式置
 * null，避免内容里的元素采样到录有自己的背景层（自采样）。
 * 脚手架底色透明，页面底色由调用者 / 主题决定。
 */
@Composable
fun CouiScreenHost(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val backdrop = rememberPageBackdrop()
    PublishNavBackdrop(backdrop)
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    val popupBlur = rememberPopupMaterialBlur(backdrop)
    CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
        Scaffold(
            modifier = modifier,
            topBar = {
                CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                    topBar()
                }
            },
            bottomBar = {
                CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                    bottomBar()
                }
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            Box(
                Modifier.fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                CompositionLocalProvider(
                    // 内容区不提供材质背景（null）：防止自采样。
                    LocalMaterialBackdrop provides null,
                    LocalPopupMaterialBlur provides popupBlur,
                ) {
                    content(innerPadding)
                }
            }
        }
    }
}
