package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork

internal fun RelatedWork.toCard() = DramaCard(series.id, series.title, series.cover, episodeCount, series.description)

/** Other seasons and same-IP works. Tapping an on-line work opens it; an upcoming one can be reserved. */
@Composable
internal fun RelatedWorksSection(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    horizontalPadding: Int = 0,
) {
    if (state.related.isEmpty()) return
    val account by accountModel.state.collectAsStateWithLifecycle()
    val owner = accountModel.ownerKey
    var confirmation by remember(state.selectedCard?.id, owner) { mutableStateOf<RelatedWork?>(null) }
    var cancellation by remember(state.selectedCard?.id, owner) { mutableStateOf<DramaCard?>(null) }
    val signedIn = account.sessionStatus == AccountSessionStatus.LOGGED_IN
    val posterScrim = remember {
        Brush.verticalGradient(
            0f to Color.Transparent,
            0.45f to Color.Black.copy(alpha = 0.45f),
            1f to Color.Black.copy(alpha = 0.78f),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "相关作品",
            modifier = Modifier.padding(horizontal = horizontalPadding.dp),
            color = Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("related_works"),
            contentPadding = PaddingValues(horizontal = horizontalPadding.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.related, key = { it.series.id }) { work ->
                val reservedCard = account.reservationCard(work.series.id)
                val reserved = reservedCard != null
                val busy = (reservedCard?.id?.removePrefix("reservation:") ?: work.series.id) in account.reservationBusyIds
                val onReserve = {
                    if (!signedIn) model.selectTab(AppTab.ACCOUNT)
                    else if (reservedCard != null) cancellation = reservedCard
                    else confirmation = work
                }
                val cardClickable = if (work.upcoming) !busy && !reserved else true

                Column(
                    modifier = Modifier
                        .width(104.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = cardClickable) {
                            if (work.upcoming) onReserve() else model.openDrama(work.toCard())
                        }
                        .testTag("related_${work.series.id}"),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(DramaPosterRatio)
                            .clip(RoundedCornerShape(12.dp)),
                    ) {
                        Cover(work.series.cover, work.series.title, Modifier.fillMaxSize())

                        // Season / relation badge anchored neatly inside the top-left of the poster.
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xB814151A),
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                        ) {
                            Text(
                                text = work.season.ifBlank { "相关" },
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }

                        // Integrated reservation capsule on upcoming posters so every card shares one clean baseline.
                        if (work.upcoming) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .background(posterScrim),
                            )
                            val pillColor = when {
                                reserved -> Color(0xCC1B1D24)
                                busy -> Orange.copy(alpha = 0.78f)
                                else -> Orange
                            }
                            val pillContentColor = if (reserved) Color.White.copy(alpha = 0.88f) else OnOrange
                            val pillBorder = if (reserved) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)) else null
                            Surface(
                                onClick = onReserve,
                                enabled = !busy,
                                shape = CircleShape,
                                color = pillColor,
                                border = pillBorder,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(6.dp)
                                    .height(28.dp)
                                    .testTag("related_reserve_${work.series.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!busy) {
                                        Icon(
                                            imageVector = if (reserved) AppIcons.Check else AppIcons.Bookmark,
                                            contentDescription = null,
                                            tint = pillContentColor,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        text = when {
                                            busy -> "处理中…"
                                            reserved -> "取消预约"
                                            signedIn -> "预约"
                                            else -> "登录预约"
                                        },
                                        color = pillContentColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = work.series.title,
                        color = Ink,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (work.upcoming) {
                        Text(
                            text = work.releaseText.ifEmpty { "待上线" },
                            color = AccentInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("related_release_${work.series.id}"),
                        )
                    } else {
                        Text(
                            text = work.series.badge,
                            color = Muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    cancellation?.let { card ->
        CancelReservationDialog(card.title, onDismiss = { cancellation = null }) {
            cancellation = null
            accountModel.cancelReservation(card, expectedOwner = owner)
        }
    }

    confirmation?.let { work ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("预约这部作品？") },
            text = {
                Text(
                    "将在红果账号中预约《${work.series.title}》" +
                        work.releaseText.takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty() +
                        "，上线后可在账号的预约列表查看。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmation = null; accountModel.reserve(work, expectedOwner = owner) },
                    modifier = Modifier.testTag("related_reserve_confirm"),
                ) { Text("预约") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } },
        )
    }
}
