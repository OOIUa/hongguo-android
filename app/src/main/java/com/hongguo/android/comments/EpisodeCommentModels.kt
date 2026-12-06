// SPDX-License-Identifier: GPL-3.0-only
// Episode comments based on Amor5207/lvguo-core faa878c3 and OOIUa/hongguo-ios.
package com.hongguo.android.comments

import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.ProfileRules
import com.hongguo.account.protocol.parseObject
import com.hongguo.account.protocol.str
import com.hongguo.account.protocol.validIdentifier
import org.json.JSONArray
import org.json.JSONObject

internal data class EpisodeComment(
    val id: String,
    val author: String,
    val avatarUrl: String?,
    val text: String,
    val createdAtMillis: Long?,
    val likes: Int,
)

internal data class EpisodeCommentPage(val comments: List<EpisodeComment>, val nextCursor: String?)

internal class EpisodeCommentSendUnconfirmedException :
    IllegalStateException("发送结果尚未确认，请刷新评论核对，避免重复发送。")

internal object EpisodeCommentProtocol {
    const val HOST = "api5-normal-sinfonlinea.fqnovel.com"
    const val SEND_PATH = "/novel/commentapi/comment/add/v1/"
    const val MAX_TEXT_LENGTH = 200
    private val avatarKeys = listOf("expand_user_avatar", "user_avatar", "avatar", "avatar_url", "avatar_large_url", "avatar_large", "avatar_medium", "avatar_thumb")
    private enum class ReadScope { Exact, Unreported, Conflict }

    fun listPath(episodeId: String): String = "/novel/commentapi/comment/list/$episodeId/v1/"

    fun listBody(seriesId: String, episodeId: String, cursor: String?): ByteArray {
        validateIds(seriesId, episodeId)
        if (cursor != null) validateCursor(cursor)
        return JSONObject()
            .put("aid", 8662).put("comment_source", 4).put("server_channel", 18)
            .put("group_id", episodeId).put("group_type", 30).put("comment_type", 4)
            .put("sort", 1).put("count", 20).put("need_count", true)
            .put("cursor", cursor.orEmpty()).put("compliance_status", 0)
            .put("business_param", JSONObject().put("book_id", seriesId).put("req_type", 0).put("need_count", true))
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun sendBody(seriesId: String, episodeId: String, text: String): ByteArray {
        validateIds(seriesId, episodeId)
        val clean = text.trim()
        require(clean.isNotEmpty()) { "请输入评论。" }
        require(clean.codePointCount(0, clean.length) <= MAX_TEXT_LENGTH) { "评论不能超过 $MAX_TEXT_LENGTH 字。" }

        val shark = JSONObject().put("enter_from", "MainFragmentActivity").put("page_list", "MainFragmentActivity").put("previous_page", "")
        val business = JSONObject().put("book_id", seriesId).put("has_aigc_content", false).put("ignore_urge_rule", false)
            .put("log_extra", JSONObject()).put("offset", 0).put("preset_text_id", "")
            .put("shark_param", shark).put("text_feature", JSONObject())
        return JSONObject()
            .put("aid", 8662).put("commit_source", 3).put("data_type", 4).put("group_type", 30)
            .put("group_id", episodeId).put("text", clean).put("rich_text", JSONArray()).put("image_data", JSONArray())
            .put("business_param", business).toString().toByteArray(Charsets.UTF_8)
    }

    fun page(root: JSONObject, seriesId: String, episodeId: String, cursor: String?): EpisodeCommentPage {
        checkResult(root, sending = false)
        val data = root.optJSONObject("data") ?: throw invalidResult()
        val info = data.optJSONObject("common_list_info") ?: throw invalidResult()
        val hasMore = when (info.opt("has_more")?.toString()?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> throw invalidResult()
        }
        val rows = data.optJSONArray("data_list")
            ?: if (!hasMore && info.str("total") == "0" && data.isNull("data_list")) JSONArray() else throw invalidResult()
        val exact = mutableListOf<EpisodeComment>()
        val compatible = mutableListOf<EpisodeComment>()
        var hasConflict = false
        for (index in 0 until minOf(rows.length(), 100)) {
            val row = rows.optJSONObject(index)?.optJSONObject("comment") ?: continue
            val comment = parseComment(row, visibleOnly = true) ?: continue
            when (readScope(row, seriesId, episodeId)) {
                ReadScope.Exact -> {
                    exact.add(comment)
                    compatible.add(comment)
                }
                ReadScope.Unreported -> compatible.add(comment)
                ReadScope.Conflict -> hasConflict = true
            }
        }
        if (hasConflict && exact.isEmpty()) {
            throw AccountProtocolException("评论结果与当前分集不一致，请刷新评论。")
        }
        val comments = (if (hasConflict) exact else compatible).distinctBy(EpisodeComment::id)

        if (!hasMore) return EpisodeCommentPage(comments, null)
        val next = scalar(info.opt("cursor"))
        validateCursor(next)
        if (next == cursor || cursorOffset(next)?.let { it <= (cursor?.let(::cursorOffset) ?: 0L) } == true) {
            throw invalidCursor()
        }
        return EpisodeCommentPage(comments, next)
    }

    fun postedComment(root: JSONObject, seriesId: String, episodeId: String): EpisodeComment? {
        checkResult(root, sending = true)
        val data = root.optJSONObject("data")
        val row = data?.optJSONObject("comment_info") ?: data?.optJSONObject("comment")
            ?: root.optJSONObject("comment") ?: data ?: return null
        return if (matchesScope(row, seriesId, episodeId)) parseComment(row, visibleOnly = false) else null
    }

    private fun validateIds(seriesId: String, episodeId: String) {
        require(validIdentifier(seriesId) && validIdentifier(episodeId)) { "剧集或分集编号无效。" }
    }

    private fun validateCursor(cursor: String) {
        if (cursor.isEmpty() || cursor.toByteArray(Charsets.UTF_8).size > 8192 || cursor.any(Char::isISOControl)) throw invalidCursor()
    }

    private fun cursorOffset(cursor: String): Long? = try {
        scalar(parseObject(cursor).opt("offset")).toLongOrNull()
    } catch (_: AccountProtocolException) { null }

    private fun invalidCursor() = AccountProtocolException("评论分页未能继续，请刷新评论。")

    private fun invalidResult() = AccountProtocolException("评论服务未返回有效数据，请稍后重试。")

    private fun checkResult(root: JSONObject, sending: Boolean) {
        fun checkCode(raw: Any?) {
            val code = scalar(raw).toIntOrNull() ?: throw if (sending) EpisodeCommentSendUnconfirmedException() else invalidResult()
            if (code == 1003 || code == 103006) {
                throw AccountProtocolException("登录会话已失效，请重新登录。", code, requiresLogin = true, businessRefusal = true)
            }
            if (code != 0) throw AccountProtocolException("红果未接受评论请求（错误码 $code）。", code, businessRefusal = true)
        }
        checkCode(root.opt("code"))
        root.optJSONObject("BaseResp")?.takeIf { it.has("StatusCode") }?.let { checkCode(it.opt("StatusCode")) }
    }

    private fun matchesScope(row: JSONObject, seriesId: String, episodeId: String): Boolean {
        val common = row.optJSONObject("common")
        val expand = row.optJSONObject("expand")
        return matchesId(episodeId, common?.opt("group_id"), row.opt("group_id")) &&
            matchesId(seriesId, expand?.opt("book_id"), common?.opt("book_id"), row.opt("book_id"))
    }

    private fun readScope(row: JSONObject, seriesId: String, episodeId: String): ReadScope {
        val common = row.optJSONObject("common")
        val groups = listOfNotNull(scopeId(common?.opt("group_id")), scopeId(row.opt("group_id")))
        if (groups.any { it != episodeId }) return ReadScope.Conflict
        // The exact video ID identifies this episode even when the book metadata uses an alternate ID.
        if (groups.isNotEmpty()) return ReadScope.Exact
        val expand = row.optJSONObject("expand")
        return if (matchesId(seriesId, expand?.opt("book_id"), common?.opt("book_id"), row.opt("book_id"))) {
            ReadScope.Unreported
        } else {
            ReadScope.Conflict
        }
    }

    private fun matchesId(expected: String, vararg fields: Any?): Boolean =
        fields.firstNotNullOfOrNull(::scopeId)?.let { it == expected } ?: true

    private fun scopeId(field: Any?): String? {
        if (field == null || field === JSONObject.NULL || field == "") return null
        return scalar(field).takeUnless { it == "0" }
    }

    private fun parseComment(row: JSONObject, visibleOnly: Boolean): EpisodeComment? {
        val common = row.optJSONObject("common") ?: return null
        if (visibleOnly && common.has("status") && scalar(common.opt("status")) != "1") return null
        val id = row.str("comment_id").ifEmpty { row.str("id") }
        val text = common.optJSONObject("content")?.str("text").orEmpty()
        if (!validIdentifier(id) || text.isEmpty()) return null
        val user = common.optJSONObject("user_info")
        val base = user?.optJSONObject("base_info")
        val author = base?.str("user_name").orEmpty().ifEmpty { user?.str("user_name").orEmpty().ifEmpty { "红果用户" } }
        val timestamp = common.str("create_timestamp").toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }
        val likes = row.optJSONObject("stat")?.str("digg_count")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        return EpisodeComment(id, author.takeScalars(120), avatar(base, user), text.takeScalars(2000), timestamp?.times(1000), likes)
    }

    private fun avatar(base: JSONObject?, user: JSONObject?): String? {
        for (node in listOfNotNull(base, user)) for (key in avatarKeys) {
            val value = node.opt(key)
            if (value is JSONObject) {
                val urls = value.optJSONArray("url_list") ?: continue
                for (index in 0 until urls.length()) ProfileRules.safeImageUrl(urls.opt(index))?.let { return it }
            } else ProfileRules.safeImageUrl(value)?.let { return it }
        }
        return null
    }

    private fun scalar(value: Any?): String = if (value is String || value is Number) value.toString() else ""

    private fun String.takeScalars(limit: Int): String =
        if (codePointCount(0, length) <= limit) this else substring(0, offsetByCodePoints(0, limit))
}
