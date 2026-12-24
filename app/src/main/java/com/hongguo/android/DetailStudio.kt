// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A detail-local search, independent of the user's search results and the related-works shelf. */
internal class StudioCatalog(
    detail: DramaDetail, card: DramaCard, val version: Int,
    private val search: suspend (String, Int) -> DramaPage,
) {
    val seriesId = detail.id
    private val title = detail.title.ifBlank { card.title }.trim()
    var name by mutableStateOf(detail.studio.ifBlank { card.studio }.trim())
        private set
    private var checkedName = name.isNotEmpty() || title.isEmpty()
    var works by mutableStateOf(emptyList<DramaCard>())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    private var offset = 0

    suspend fun resolveName() {
        if (checkedName) return
        checkedName = true
        try {
            // A title alone cannot identify a production. Remakes can have the same name.
            name = search(title, 0).items.firstOrNull { it.id == seriesId && it.studio.isNotBlank() }?.studio.orEmpty().trim()
        } catch (cancelled: CancellationException) {
            checkedName = false
            throw cancelled
        } catch (_: Exception) {
            // An unavailable optional credit should not make the detail screen fail.
        }
    }

    suspend fun loadMore() {
        if (loading || name.isBlank() || !hasMore) return
        loading = true
        failed = false
        try {
            val page = search(name, offset)
            val matches = page.items.filter { it.id.isNotBlank() && it.id != seriesId && it.studio.trim() == name }
            works = (works + matches).distinctBy(DramaCard::id)
            hasMore = page.hasMore && page.nextOffset > offset
            offset = page.nextOffset
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    suspend fun loadFirstPage() {
        if (offset == 0 && !failed) loadMore()
    }
}

@Composable
internal fun DetailStudioSection(tags: List<String>, studio: StudioCatalog?, onOpen: (DramaCard) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tags.isNotEmpty()) LazyRow(
            Modifier.fillMaxWidth().testTag("detail_tags"),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(tags) { tag ->
                Text(tag, color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.background(SoftOrange, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        if (studio == null || studio.name.isBlank()) return@Column
        var expanded by rememberSaveable(studio.seriesId) { mutableStateOf(false) }
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(CardSurface)
                .clickable(role = Role.Button, onClickLabel = if (expanded) "收起同制作方作品" else "展开同制作方作品") {
                    expanded = !expanded
                }
                .testTag("detail_studio").heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(AppIcons.Movie, null, Modifier.size(18.dp), tint = AccentInk)
            Text("制作方 · ${studio.name}", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Text(if (expanded) "收起" else "更多作品", color = Muted, fontSize = 12.sp)
            Icon(if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore, null, Modifier.size(18.dp), tint = Muted)
        }
        if (expanded) {
            LaunchedEffect(studio) { studio.loadFirstPage() }
            StudioWorks(studio, onOpen)
        }
    }
}

@Composable
private fun StudioWorks(studio: StudioCatalog, onOpen: (DramaCard) -> Unit) {
    val scope = rememberCoroutineScope()
    LazyRow(
        Modifier.fillMaxWidth().testTag("detail_studio_works"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(studio.works, key = { it.id }) { card ->
            Column(Modifier.width(104.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { onOpen(card) }.testTag("detail_studio_work_${card.id}"),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Cover(card.cover, card.title, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio).clip(RoundedCornerShape(12.dp)))
                Text(card.title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item {
            when {
                studio.loading -> Text("正在加载…", color = Muted, fontSize = 13.sp)
                studio.hasMore -> Text(if (studio.failed) "加载失败，点此重试" else "加载更多作品",
                    color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(SoftOrange)
                        .clickable(role = Role.Button) { scope.launch { studio.loadMore() } }
                        .testTag("detail_studio_more").padding(14.dp))
                studio.works.isEmpty() -> Text("暂未找到该制作方的其他作品", color = Muted, fontSize = 13.sp)
            }
        }
    }
}
