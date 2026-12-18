package com.hongguo.android

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.FavoriteRemovalIssue
import com.hongguo.account.ReservationResult
import com.hongguo.account.protocol.ReservationOrigin

@Composable
internal fun FavoriteRemovalDialog(
    issue: FavoriteRemovalIssue?,
    onHide: (FavoriteRemovalIssue) -> Unit,
    onRecheck: (FavoriteRemovalIssue) -> Unit,
    onDismiss: (FavoriteRemovalIssue) -> Unit,
) {
    if (issue == null) return
    AlertDialog(
        modifier = Modifier.testTag("favorite_removal_dialog"),
        onDismissRequest = { onDismiss(issue) },
        title = { Text("收藏仍在列表中") },
        text = {
            Text(
                "《${issue.title}》\n${issue.message}\n\n你可以只在本机为当前账号隐藏此剧，不影响云端收藏。重新收藏即可恢复。",
                modifier = Modifier.verticalScroll(rememberScrollState()),
                fontSize = 14.sp, lineHeight = 21.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = { onHide(issue) }, modifier = Modifier.testTag("favorite_removal_hide")) {
                Text("仅从本机移除")
            }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(issue) }, modifier = Modifier.testTag("favorite_removal_dismiss")) {
                Text("取消")
            }
            TextButton(onClick = { onRecheck(issue) }, modifier = Modifier.testTag("favorite_removal_recheck")) {
                Text("核对云端")
            }
        },
    )
}

/** Owned by the app shell so scrolling or leaving a detail page cannot hide the result. */
@Composable
internal fun ReservationResultDialog(result: ReservationResult?, onDismiss: (ReservationResult) -> Unit) {
    result?.let { notice ->
        AlertDialog(
            modifier = Modifier.testTag("reservation_result"),
            onDismissRequest = { onDismiss(notice) },
            title = { Text("预约结果") },
            text = { Text("《${notice.title}》\n\n${notice.message}", modifier = Modifier.testTag("reservation_result_message"), fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { onDismiss(notice) }, modifier = Modifier.testTag("reservation_result_dismiss")) { Text("知道了") }
            },
        )
    }
}

@Composable
internal fun CancelReservationButton(
    card: DramaCard,
    account: AccountState,
    accountModel: AccountViewModel,
    origin: ReservationOrigin = ReservationOrigin.DEFAULT,
    localReady: Boolean = true,
) {
    val action = account.reservationAction(card.id, card, accountModel.sessionKey, accountModel.ownerKey, localReady)
    var confirming by remember(card.id, action, origin) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        action.sourceLabel?.let { source ->
            Surface(shape = RoundedCornerShape(5.dp), color = Cream, modifier = Modifier.weight(1f, fill = false)) {
                Text(source, color = AccentInk, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        TextButton(
            onClick = { confirming = true },
            enabled = action.enabled,
            modifier = Modifier.testTag("reservation_cancel_${card.id}").reservationFocus(),
        ) { Text(action.label, fontSize = 12.sp) }
    }
    if (confirming) {
        ReservationConfirmation(action, accountModel, card.title, origin = origin) { confirming = false }
    }
}

@Composable
internal fun CancelReservationDialog(
    title: String,
    onDismiss: () -> Unit,
    onLocal: (() -> Unit)? = null,
    onConfirm: (() -> Unit)? = null,
) {
    val both = onLocal != null && onConfirm != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (both) "取消哪一份预约？" else "取消预约？") },
        text = {
            Text(when {
                both -> "《$title》在本机和红果账号中都有预约。取消其中一份后，另一份仍会保留。"
                onLocal != null -> "将从本机的「我的预约」中移除《$title》。"
                else -> "将在红果账号中取消《$title》的预约。"
            })
        },
        confirmButton = {
            if (onLocal != null) {
                TextButton(onClick = onLocal, modifier = Modifier.testTag("reservation_cancel_local_confirm").reservationFocus()) {
                    Text("取消本机预约")
                }
            }
            if (onConfirm != null) {
                TextButton(onClick = onConfirm, modifier = Modifier.testTag("reservation_cancel_confirm").reservationFocus()) {
                    Text(if (both) "取消账号预约" else "取消预约")
                }
            }
        },
        dismissButton = { ReservationDismissButton("保留预约", onDismiss) },
    )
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
        AlertDialog(
            onDismissRequest = onDismissLogout,
            icon = { Icon(if (localReset) AppIcons.Delete else AppIcons.Person, null, tint = AccentInk) },
            title = { Text(if (localReset) "清除本机保存的登录态？" else "退出红果账号？") },
            text = {
                Text(if (localReset) "将清除本机登录信息，无法读取的账号片单缓存也会一起清除。之后需要重新登录。游客记录保留。"
                    else "将退出${accountLabel ?: "本机保存的红果账号"}并停止账号同步，未登录时的记录保留。", fontSize = 14.sp)
            },
            confirmButton = {
                TextButton(onClick = onLogout, modifier = Modifier.testTag("account_logout_confirm")) {
                    Text(if (localReset) "清除登录态" else "退出账号")
                }
            },
            dismissButton = { TextButton(onClick = onDismissLogout) { Text("取消") } },
        )
    }
    removeTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = onDismissRemove,
            icon = { Icon(AppIcons.Delete, null, tint = AccentInk) },
            title = { Text("取消收藏？") },
            text = { Text("将取消收藏《${entry.card.title}》。", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { onRemove(entry) }, modifier = Modifier.testTag("account_remove_favorite_confirm")) {
                    Text("取消收藏")
                }
            },
            dismissButton = { TextButton(onClick = onDismissRemove) { Text("保留") } },
        )
    }
}
