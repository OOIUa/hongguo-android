package com.hongguo.android

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hongguo.account.ReservationResult
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog

/**
 * phase9 在这里用的是项目自己的 `CouiConfirmDialog`（OverlayDialog +
 * DialogButtonBar，见反编译 `CouiDialogsKt.java`）；MainActivity 根部已是
 * COUI Scaffold（`io.github.suqi8.coui.kmp.basic.Scaffold`），各 tab 页 /
 * 详情页 / 设置页都在它的 content 里渲染，所以这里直接用 COUI 的
 * `OverlayDialog`（根 Scaffold 的弹窗宿主）+ `panelBlur` 的 dialog 材质模糊，
 * 与组3（LibraryScreen、RelatedWorksSection）一致；按钮排布与 phase9 一致：
 * 取消放 negative，确认放 positive 且 recommended。
 *
 * 注意：`DialogButtonBarAction` 没有 modifier 槽位，原来挂在确认按钮上的
 * testTag（reservation_result_dismiss / account_logout_confirm /
 * account_remove_favorite_confirm）无法保留，见组内汇报。
 */

/** Owned by the app shell so scrolling or leaving a detail page cannot hide the result. */
@Composable
internal fun ReservationResultDialog(result: ReservationResult?, onDismiss: (ReservationResult) -> Unit) {
    result?.let { notice ->
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayDialog(
            show = true,
            modifier = Modifier.testTag("reservation_result"),
            title = "预约结果",
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            onDismissRequest = { onDismiss(notice) },
            customContent = {
                Text(
                    "《${notice.title}》\n\n${notice.message}",
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .testTag("reservation_result_message"),
                    style = COUITheme.textStyles.bodyM,
                )
            },
        ) {
            DialogButtonBar(
                negative = null,
                positive = DialogButtonBarAction(
                    text = "知道了",
                    recommended = true,
                    onClick = { onDismiss(notice) },
                ),
            )
        }
    }
}

/** Explicit confirmations are tied to a specific account operation, never a whole list. */
@Composable
internal fun AccountConfirmationDialogs(
    logoutRequested: Boolean,
    onDismissLogout: () -> Unit,
    onLogout: () -> Unit,
    removeTarget: LibraryEntry?,
    onDismissRemove: () -> Unit,
    onRemove: (LibraryEntry) -> Unit,
    accountLabel: String? = null,
    localReset: Boolean = false,
) {
    if (logoutRequested) {
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayDialog(
            show = true,
            title = if (localReset) "清除本机保存的登录态？" else "退出红果账号？",
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            onDismissRequest = onDismissLogout,
            customContent = {
                Text(
                    if (localReset) "将清除这台设备保存的红果登录信息，之后需要重新登录。未登录时的记录保留。"
                    else "将退出${accountLabel ?: "本机保存的红果账号"}并停止账号同步，未登录时的记录保留。",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = COUITheme.textStyles.bodyM,
                )
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(text = "取消", onClick = onDismissLogout),
                positive = DialogButtonBarAction(
                    text = if (localReset) "清除登录态" else "退出账号",
                    recommended = true,
                    onClick = onLogout,
                ),
            )
        }
    }
    removeTarget?.let { entry ->
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayDialog(
            show = true,
            title = "取消收藏？",
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            onDismissRequest = onDismissRemove,
            customContent = {
                Text(
                    "将取消收藏《${entry.card.title}》。",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = COUITheme.textStyles.bodyM,
                )
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(text = "保留", onClick = onDismissRemove),
                positive = DialogButtonBarAction(
                    text = "取消收藏",
                    recommended = true,
                    onClick = { onRemove(entry) },
                ),
            )
        }
    }
}
