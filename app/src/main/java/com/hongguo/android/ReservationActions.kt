// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.ReservationOrigin

/** Keep the remote's focus visible on both TV and keyboard-operated displays. */
@Composable
internal fun Modifier.reservationFocus(shape: Shape = CircleShape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, AccentInk, shape) else Modifier)
}

@Composable
internal fun ReservationDismissButton(label: String, onDismiss: () -> Unit) {
    val dismiss = remember { FocusRequester() }
    TextButton(onClick = onDismiss, modifier = Modifier.focusRequester(dismiss).reservationFocus()) { Text(label) }
    if (LocalInputModeManager.current.inputMode == InputMode.Keyboard) {
        LaunchedEffect(dismiss) { dismiss.requestFocus() }
    }
}

/** A displayed card may refer to two independent reservations with different identifiers. */
internal data class ReservationAction(
    val session: String,
    val owner: String?,
    val localId: String?,
    val cloudCard: DramaCard?,
    val busy: Boolean,
    val enabled: Boolean,
) {
    val reserved get() = localId != null || cloudCard != null
    val sourceLabel get() = when {
        localId == null -> null
        cloudCard == null -> "本机"
        else -> "本机和账号"
    }
    val label get() = when {
        busy -> "处理中…"
        reserved -> "取消预约"
        owner == null -> "本机预约"
        else -> "预约"
    }
}

internal fun AccountState.reservationAction(
    id: String,
    card: DramaCard?,
    session: String,
    owner: String?,
    localReady: Boolean,
): ReservationAction {
    val localId = card?.let { localReservationIds[it.id] }
    val cloudCard = if (card == null || localId == null) card else cloudReservationCards[card.id]
    val changingAccount = sessionStatus == AccountSessionStatus.RESTORING ||
        (sessionStatus == AccountSessionStatus.LOGGED_IN) != (owner != null)
    val writing = id.removePrefix("reservation:") in reservationBusyIds ||
        cloudCard?.id?.removePrefix("reservation:")?.let { it in reservationBusyIds } == true ||
        card?.let { reservationItemIds[it.id] }?.let { it in reservationBusyIds } == true
    val enabled = !changingAccount && !writing && when {
        cloudCard != null -> owner != null && !busy
        localId != null || owner == null -> localReady
        else -> !busy
    }
    return ReservationAction(session, owner, localId, cloudCard, writing, enabled)
}

@Composable
internal fun ReservationConfirmation(
    action: ReservationAction,
    accountModel: AccountViewModel,
    title: String,
    work: RelatedWork? = null,
    confirmTag: String = "",
    origin: ReservationOrigin = ReservationOrigin.DEFAULT,
    onDismiss: () -> Unit,
) {
    fun confirm(write: () -> Unit) {
        onDismiss()
        if (action.enabled && action.session == accountModel.sessionKey && action.owner == accountModel.ownerKey) write()
    }

    if (action.reserved) {
        CancelReservationDialog(
            title = title,
            onDismiss = onDismiss,
            onLocal = action.localId?.let { id ->
                { confirm { accountModel.cancelLocalReservation(id, expectedSession = action.session) } }
            },
            onConfirm = action.cloudCard?.let { original ->
                { confirm { accountModel.cancelReservation(original, expectedOwner = action.owner, origin = origin) } }
            },
        )
        return
    }
    if (work == null) return
    val local = action.owner == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (local) "在本机预约？" else "预约这部作品？") },
        text = {
            val release = work.releaseText.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
            Text(if (local) "《$title》${release}将保存在本机的「我的预约」中，不会同步到红果账号。"
                else "将在红果账号中预约《$title》$release，上线后可在账号的预约列表查看。")
        },
        confirmButton = {
            TextButton(
                onClick = {
                    confirm {
                        if (local) accountModel.reserveLocal(work, expectedSession = action.session)
                        else accountModel.reserve(work, expectedOwner = action.owner)
                    }
                },
                modifier = Modifier.testTag(confirmTag).reservationFocus(),
            ) { Text(if (local) "本机预约" else "预约") }
        },
        dismissButton = { ReservationDismissButton("取消", onDismiss) },
    )
}
