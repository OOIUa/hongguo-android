package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork

internal fun RelatedWork.toCard() = DramaCard(series.id, series.title, series.cover, episodeCount, series.description, studio = studio)

/** Other seasons and same-IP works. Tapping an on-line work opens it; an upcoming one can be reserved. */
@Composable
internal fun RelatedWorksSection(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    horizontalPadding: Int = 0,
) {
    if (state.related.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding.dp)) {
        // Leave room for whole cards, including their titles and badges, at either scroll limit.
        val spacing = 12.dp
        val columns = ((maxWidth + spacing) / (100.dp + spacing)).toInt().coerceAtLeast(1)
        val cardWidth = (maxWidth + spacing) / columns - spacing
        RelatedWorksShelf(state, model, accountModel, cardWidth, spacing)
    }
}

@Composable
private fun RelatedWorksShelf(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    cardWidth: Dp,
    spacing: Dp,
) {
    val account by accountModel.reservationState.collectAsStateWithLifecycle()
    val local by accountModel.localState.collectAsStateWithLifecycle()
    val owner = accountModel.ownerKey
    val session = accountModel.sessionKey
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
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
            color = Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("related_works"),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(state.related, key = { it.series.id }) { work ->
                val reservedCard = account.reservationCard(work.series.id)
                val action = account.reservationAction(work.series.id, reservedCard, session, owner, local.ready)
                val reserved = action.reserved
                var confirming by remember(state.selectedCard?.id, work.series.id, action) { mutableStateOf(false) }
                val onReserve = { confirming = true }
                if (work.upcoming && confirming) {
                    ReservationConfirmation(action, accountModel, work.series.title, work, "related_reserve_confirm") {
                        confirming = false
                    }
                }
                // A D-pad should land only once per upcoming work, on its reservation button.
                val cardClickable = !work.upcoming || (!keyboard && action.enabled && !reserved)

                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .then(if (work.upcoming) Modifier else Modifier.reservationFocus(RoundedCornerShape(12.dp)))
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
                                !action.enabled -> Orange.copy(alpha = 0.78f)
                                else -> Orange
                            }
                            val pillContentColor = if (reserved) Color.White.copy(alpha = 0.88f) else OnOrange
                            val pillBorder = if (reserved) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)) else null
                            Surface(
                                onClick = onReserve,
                                enabled = action.enabled,
                                shape = CircleShape,
                                color = pillColor,
                                border = pillBorder,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(6.dp)
                                    .height(28.dp)
                                    .testTag("related_reserve_${work.series.id}")
                                    .reservationFocus(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!action.busy) {
                                        Icon(
                                            imageVector = if (reserved) AppIcons.Check else AppIcons.Bookmark,
                                            contentDescription = null,
                                            tint = pillContentColor,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        text = action.label,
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
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                    )
                    if (work.upcoming) {
                        Text(
                            text = action.sourceLabel?.let { "$it · " }.orEmpty() + work.releaseText.ifEmpty { "待上线" },
                            color = AccentInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.testTag("related_release_${work.series.id}").basicMarquee(iterations = Int.MAX_VALUE),
                        )
                    } else {
                        Text(
                            text = work.series.badge,
                            color = Muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                        )
                    }
                }
            }
        }
    }
}
