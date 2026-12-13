package com.hongguo.android

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.ReservationResult
import com.hongguo.account.protocol.ReservationOrigin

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
) {
    val owner = accountModel.ownerKey
    val busy = card.id.removePrefix("reservation:") in account.reservationBusyIds ||
        account.reservationItemIds[card.id].orEmpty() in account.reservationBusyIds
    val enabled = owner != null && !account.busy && !busy
    var confirming by remember(card.id, owner, origin, enabled) { mutableStateOf(false) }
    TextButton(
        onClick = { confirming = true },
        enabled = enabled,
        modifier = Modifier.testTag("reservation_cancel_${card.id}"),
    ) { Text(if (busy) "处理中…" else "取消预约", fontSize = 12.sp) }
    if (confirming) {
        CancelReservationDialog(card.title, onDismiss = { confirming = false }) {
            confirming = false
            accountModel.cancelReservation(card, expectedOwner = owner, origin = origin)
        }
    }
}

@Composable
internal fun CancelReservationDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("取消预约？") },
        text = { Text("将在红果账号中取消《$title》的预约。") },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("reservation_cancel_confirm")) { Text("取消预约") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("保留预约") } },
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
                Text(if (localReset) "将清除这台设备保存的红果登录信息，之后需要重新登录。未登录时的记录保留。"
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
