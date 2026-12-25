// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import java.io.IOException
import java.io.InterruptedIOException
import org.json.JSONArray
import org.json.JSONObject

/** Folder membership is independent of shelf order. A show may belong to several folders. */
data class FavoriteFolder(
    val id: String,
    val name: String,
    val seriesIds: Set<String>,
    val partial: Boolean = false,
    val detailUnavailable: Boolean = false,
)

/**
 * Both endpoints below are reads. A directory entry is a summary, not necessarily a
 * complete list of works. Never infer membership from a matching title or group name.
 */
internal class FavoriteFolderReader(
    private val ownerId: String,
    shelf: List<CloudFavorite>,
    private val post: (String, JSONObject) -> JSONObject,
) {
    private val visible = shelf.mapTo(hashSetOf()) { it.series.id }
    // Bound work across the whole refresh, including broken cursors or a large number of folders.
    private var remainingPages = 50
    private var detailsAvailable = true

    fun read(): List<FavoriteFolder> {
        val directory = linkedMapOf<Long, JSONObject>()
        var offset = 0L
        var total: Int? = null
        do {
            val first = offset == 0L
            val data = page("list", JSONObject().put("count", if (first) -1 else 20)
                .put("has_detail", !first).put("preview_items_limit", if (first) -1 else 4).put("offset", offset))
            val count = data.count("folder_count")
            if (total != null && count != null && total != count) invalid()
            total = total ?: count
            val rows = data.optJSONArray("folders")
                ?: if (count == 0 && data.isNull("folders")) JSONArray() else invalid()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: invalid()
                val id = row.folderId()
                if (directory.put(id, row) != null || directory.size > 500) invalid()
            }
            if (!data.flag("has_more")) break
            offset = data.next(offset)
        } while (true)
        // A truncated directory must not erase the user's other folders on disk.
        if (total != null && directory.size != total) invalid()
        return directory.map { (id, row) -> folder(id, row) }
    }

    private fun folder(id: Long, summary: JSONObject): FavoriteFolder {
        val name = (summary.opt("folder_name") as? String)?.filterNot(Char::isISOControl)
            ?.trim()?.take(128)?.takeIf { it.isNotEmpty() } ?: invalid()
        val folderId = id.toString()
        val count = summary.count("item_count")
        fun result(members: Members) = FavoriteFolder(folderId, name, members.videos,
            partial = members.videos.size < members.size)
        val preview = Members()
        preview.add(summary)
        // Both the 4-item preview and the complete 23-ID directory reported has_all_items=false.
        if (!summary.flag("has_more") && preview.complete(summary, count)) return result(preview)
        if (visible.isEmpty()) return FavoriteFolder(folderId, name, emptySet(), partial = true)

        var verified = Members()
        var expected = count
        var offset = 0L
        var paged = false
        try {
            while (detailsAvailable && remainingPages > 0) {
                val request = JSONObject().put("folder_id", id).put("target_id", ownerId)
                    .put("offset", offset).put("limit", if (paged) 20 else -1).put("has_detail", paged)
                val data = page("detail", request)
                if (data.folderId() != id) invalid()
                val pageCount = data.count("item_count")
                if (offset > 0 && expected != null && pageCount != null && pageCount != expected) invalid()
                expected = pageCount ?: expected
                val previousSize = verified.size
                verified.add(data)
                if (offset > 0 && verified.size == previousSize) invalid()
                if (data.flag("has_more")) {
                    offset = data.next(offset)
                    paged = true
                } else if (verified.complete(data, expected, paged)) {
                    return result(verified)
                } else {
                    if (paged) break
                    // Full detail starts a new snapshot at offset zero. Discard stale lightweight IDs.
                    verified = Members()
                    paged = true
                }
            }
        } catch (cancelled: InterruptedIOException) {
            throw cancelled
        } catch (failure: IOException) {
            // A failure in one folder cannot discard the directory or affect ordinary favorites.
            if (failure is AccountProtocolException && (failure.requiresLogin || failure.networkFailure))
                detailsAvailable = false
        }
        return FavoriteFolder(folderId, name, preview.videos + verified.videos, partial = true, detailUnavailable = true)
    }

    private fun page(kind: String, request: JSONObject): JSONObject {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        if (remainingPages-- <= 0) invalid()
        return post("/reading/distribution/bookshelf_folder/$kind/v1/", request).optJSONObject("data") ?: invalid()
    }

    // Posts and off-shelf items count towards the server total but cannot appear as favorite videos.
    private inner class Members {
        private val ids = hashSetOf<String>()
        val videos = linkedSetOf<String>()
        val size get() = ids.size

        private var malformed = false

        fun complete(data: JSONObject, expected: Int?, paged: Boolean = false): Boolean {
            if (malformed) return false
            return if (expected != null) size == expected
                else !data.isNull("items") && (paged || data.flag("has_all_items"))
        }

        fun add(data: JSONObject) {
            if (data.isNull("items")) return
            val items = data.optJSONArray("items")
            if (items == null) {
                malformed = true
                return
            }
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index)
                if (item == null) {
                    malformed = true
                    continue
                }
                val id = item.str("item_id")
                if (id.isEmpty() || id.any { it !in '0'..'9' }) {
                    malformed = true
                    continue
                }
                ids.add(id)
                if (!item.isNull("post_detail") && item.isNull("video_detail")) continue
                if (id in visible) videos.add(id)
            }
        }
    }

    private fun JSONObject.folderId() = str("folder_id").toLongOrNull()?.takeIf { it > 0 } ?: invalid()
    private fun JSONObject.count(key: String) = if (isNull(key)) null else str(key).toIntOrNull()?.takeIf { it >= 0 } ?: invalid()
    private fun JSONObject.flag(key: String) = optBoolean(key) || optInt(key) == 1
    private fun JSONObject.next(offset: Long) = str("next_offset").toLongOrNull()?.takeIf { it > offset } ?: invalid()
    private fun invalid(): Nothing = throw IOException("收藏夹数据格式不完整")
}
