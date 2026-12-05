package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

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
    val signedIn = account.sessionStatus == AccountSessionStatus.LOGGED_IN
    val posterScrim = remember {
        Brush.verticalGradient(
            0f to Color.Transparent,
            0.45f to Color.Black.copy(alpha = 0.45f),
            1f to Color.Black.copy(alpha = 0.78f),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("相关作品",
            style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = horizontalPadding.dp),
            color = COUITheme.colorScheme.labelPrimary
        )
        LazyRow(Modifier.fillMaxWidth().testTag("related_works"), contentPadding = PaddingValues(horizontal = horizontalPadding.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.related, key = { it.series.id }) { work ->
                val reserved = account.reservations.any { it.card.id.removePrefix("reservation:") == work.series.id }
                val busy = work.series.id in account.reservationBusyIds
                val onReserve = {
                    if (signedIn) confirmation = work else model.selectTab(AppTab.ACCOUNT)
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
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    ) {
                        Cover(work.series.cover, work.series.title, Modifier.fillMaxSize())

                        // Season / relation badge anchored neatly inside the top-left of the poster.
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                        ) {
                            Text(
                                text = work.season.ifBlank { "相关" },
                                color = Color.White,
                                style = COUITheme.textStyles.tag,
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
                                reserved -> Color.Black.copy(alpha = 0.8f)
                                busy -> COUITheme.colorScheme.primary.copy(alpha = 0.78f)
                                else -> COUITheme.colorScheme.primary
                            }
                            val pillContentColor = if (reserved) Color.White.copy(alpha = 0.88f) else COUITheme.colorScheme.onPrimary
                            val pillBorder = if (reserved) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)) else null
                            Surface(
                                onClick = onReserve,
                                enabled = !busy && !reserved,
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
                                            reserved -> "已预约"
                                            busy -> "预约中…"
                                            signedIn -> "预约"
                                            else -> "登录预约"
                                        },
                                        color = pillContentColor,
                                        style = COUITheme.textStyles.bodyXS,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = work.series.title,
                        color = COUITheme.colorScheme.labelPrimary,
                        style = COUITheme.textStyles.bodyS,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (work.upcoming) {
                        Text(
                            text = work.releaseText.ifEmpty { "待上线" },
                            color = COUITheme.colorScheme.primaryText,
                            style = COUITheme.textStyles.bodyXS,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("related_release_${work.series.id}"),
                        )
                    } else {
                        Text(
                            text = work.series.badge,
                            color = COUITheme.colorScheme.labelSecondary,
                            style = COUITheme.textStyles.bodyXS,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    confirmation?.let { work ->
        // 弹窗宿主由 MainActivity 的根 COUI Scaffold 提供；详情页目前没有自己的
        // CouiScreenHost，所以这里拿不到页面 backdrop，panelBlur 会回落到不透明底色。
        // 详情页迁到 CouiScreenHost 后（phase9 就是这样）模糊自动生效。
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayDialog(
            show = true,
            title = "预约这部作品？",
            summary = "将在红果账号中预约《${work.series.title}》" + work.releaseText.takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty() +
                "，上线后可在账号的预约列表查看。",
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            onDismissRequest = { confirmation = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("取消") { confirmation = null },
                positive = DialogButtonBarAction("预约", recommended = true) {
                    confirmation = null
                    accountModel.reserve(work, expectedOwner = owner)
                },
                // DialogButtonBar 没有单按钮 testTag，确认按钮的 tag 落在按钮栏上。
                modifier = Modifier.testTag("related_reserve_confirm"),
            )
        }
    }
}
