package com.hongguo.android

/**
 * 推荐流（猜你喜欢）里的「下一部」预加载判定。
 *
 * 三套主题的列表结构不同：沉浸主题是 Pager，下标与列表一一对应；普通主题的网格前面有搜索、频道、
 * 继续观看等 header；卡片主题的前五部画在普通 Column 里、根本不占网格下标。所以调用方先把网格的
 * 可见下标换算成列表下标，再交给这里的纯函数判断，避免把这些偏移散落到各自的界面代码里。
 */

/** 同时保留几个推荐预热槽：滑动时会先后预热相邻两部，留两个才能让「滑一页再点开」命中。 */
internal const val RecommendPreloadSlots = 2

/** 往回滑动时保留几个刚看过的预览会话，让「回看上一部」零网络。 */
internal const val ParkedPreviewSlots = 2

/** 当前可见位置之后的那一部；到了末尾或下标非法时为 null。 */
internal fun nextRecommendedCard(items: List<DramaCard>, visibleIndex: Int): DramaCard? {
    if (visibleIndex < 0) return null
    return items.getOrNull(visibleIndex + 1)
}

/**
 * 该不该为下一部启动预加载。
 *
 * [previewingId] 是沉浸主题正在试播的那一部：它的首集已经由预览播放器持有，再预加载一次会重复取流。
 */
internal fun shouldPreloadNextRecommendation(
    enabled: Boolean,
    items: List<DramaCard>,
    visibleIndex: Int,
    previewingId: String?,
): Boolean {
    if (!enabled) return false
    val next = nextRecommendedCard(items, visibleIndex) ?: return false
    return next.id != previewingId
}

/**
 * 卡片主题：网格里只有 `items.drop(leading)` 的那部分，前 [leading] 部画在普通 Column 里，
 * 永远进不了网格的可见范围。
 */
internal fun recommendedIndexAfterLeading(lazyIndex: Int, leading: Int): Int =
    if (lazyIndex < 0) -1 else lazyIndex + leading.coerceAtLeast(0)

/**
 * 从网格里可见项的 key 找出「下一部」。
 *
 * 两个网格都给卡片设了 `key = card.id`，而搜索、频道、榜单标题这些整行 header 的 key 是别的字符串。
 * 按 key 反查列表位置，就不必去数 header 有几个、前面跳过了几部——那些偏移随屏幕方向和主题而变。
 */
internal fun nextRecommendedAfterVisibleKeys(items: List<DramaCard>, visibleKeys: List<Any?>): DramaCard? {
    val ids = items.mapTo(HashSet()) { it.id }
    val cardId = visibleKeys.lastOrNull { it is String && it in ids } as String? ?: return null
    val index = items.indexOfFirst { it.id == cardId }
    return if (index < 0) null else items.getOrNull(index + 1)
}
