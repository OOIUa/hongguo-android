// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.FollowingStatus

/** Shared by the detail page and the portrait, landscape and library episode pickers. */
@Composable
internal fun FollowSeriesControl(detail: DramaDetail, state: HongguoUiState, model: HongguoViewModel) {
    if (!state.followingReady) return
    val account by model.followAccount.collectAsStateWithLifecycle()
    if (account.profile?.id != state.historyOwnerId) return
    val local = state.following.any { it.card.id == detail.id }
    val owner = model.followOwner?.takeIf { detail.supportsAccountFollowing() }
    val cloud = owner?.let { session ->
        FollowAccountAction(
            status = account.followingStatus[detail.id] ?: FollowingStatus(),
            pending = account.pendingFollowing[detail.id],
            sync = { model.syncFollowing(detail, it, session) },
            discard = { model.discardFollowingCheck(detail.id, session) },
        )
    }
    if (!local && detail.serializing != true && cloud?.pending == null && cloud?.status?.followed != true) return
    key(detail.id, state.historyOwnerId, owner) {
        LaunchedEffect(Unit) {
            // Merely opening an episode picker never imports the remote list or submits a write.
            if (cloud != null && cloud.pending == null) cloud.sync(null)
        }
        FollowSeriesButton(detail, local, cloud) { enabled ->
            if (model.followAccount.value.profile?.id == state.historyOwnerId) model.setLocalFollowing(detail, enabled)
        }
    }
}

internal data class FollowAccountAction(
    val status: FollowingStatus,
    val pending: Boolean?,
    val sync: (Boolean?) -> Unit,
    val discard: () -> Unit,
)

@Composable
internal fun FollowSeriesButton(
    detail: DramaDetail,
    local: Boolean,
    cloud: FollowAccountAction? = null,
    onLocal: (Boolean) -> Unit,
) {
    val eligible = detail.serializing == true && detail.episodes.isNotEmpty()
    val pending = cloud?.pending != null
    val status = cloud?.status
    val remote = status?.followed == true
    if (!eligible && !local && !remote && !pending) return
    val following = local || remote
    var confirming by remember(detail.id, local, remote, pending) { mutableStateOf(false) }
    val ink = if (following) Ink else AccentInk
    val label = when {
        status?.busy == true -> "处理中"
        pending -> "核对追更"
        status?.message != null -> "查看追更"
        remote && local -> "已追更"
        remote -> "账号已追更"
        local -> "本机已追更"
        cloud == null -> "本机追更"
        else -> "追更"
    }
    Surface(
        enabled = status?.busy != true,
        onClick = {
            when {
                pending || following || status?.message != null -> confirming = true
                cloud != null -> cloud.sync(true)
                else -> onLocal(true)
            }
        },
        shape = CircleShape,
        color = if (following) Cream else SoftOrange,
        modifier = Modifier.testTag("follow_toggle").semantics {
            stateDescription = status?.message ?: if (cloud == null) "仅保存在本机" else "红果账号追更"
        },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (status?.busy == true) CircularProgressIndicator(Modifier.size(16.dp), color = ink, strokeWidth = 2.dp)
            else Icon(when {
                pending || status?.message != null -> AppIcons.Refresh
                following -> AppIcons.Check
                else -> AppIcons.Add
            }, null, Modifier.size(16.dp), tint = ink)
            Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    if (!confirming) return

    val canSync = cloud != null && !remote && local && eligible && status?.followed == false
    val checkOnly = pending || (cloud != null && (status?.followed == null || status.message != null))
    val hint = when {
        pending -> "核对只会读取账号状态。停止核对会移除本机待核对记录，无法撤回已提交的操作。"
        checkOnly -> "可重新读取账号追更状态。"
        canSync -> "这部剧只在本机追更，可同步到红果账号。"
        remote && !local -> "这部剧只在红果账号追更。"
        remote -> "取消后将同时移除本机和红果账号的追更，收藏和观看历史会保留。"
        else -> "只移除本机追更，收藏和观看历史会保留。"
    }
    AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(if (cloud == null) "取消追更《${detail.title}》？" else "《${detail.title}》追更设置") },
        text = {
            Column {
                status?.message?.let { Text(it, color = AccentInk) }
                Text(hint)
                if (pending) {
                    TextButton(onClick = { confirming = false; cloud?.discard?.invoke() }) { Text("停止核对") }
                } else if (canSync || (checkOnly && (local || eligible)) || (remote && !local && eligible)) {
                    TextButton(onClick = { confirming = false; onLocal(!local) }) {
                        Text(when {
                            local -> "取消本机追更"
                            remote -> "在本机也追更"
                            else -> "仅在本机追更"
                        })
                    }
                }
            }
        },
        confirmButton = {
            when {
                checkOnly -> TextButton(onClick = { confirming = false; cloud?.sync?.invoke(null) }) { Text("核对账号追更") }
                canSync -> TextButton(onClick = { confirming = false; cloud?.sync?.invoke(true) }) { Text("同步到红果账号") }
                else -> TextButton(onClick = {
                    confirming = false
                    if (remote) cloud?.sync?.invoke(false) else onLocal(false)
                }, modifier = Modifier.testTag("unfollow_confirm")) {
                    Text(when {
                        remote && local -> "取消本机和账号追更"
                        remote -> "取消账号追更"
                        else -> "取消本机追更"
                    })
                }
            }
        },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(if (cloud == null) "保留追更" else "返回") } },
    )
}
