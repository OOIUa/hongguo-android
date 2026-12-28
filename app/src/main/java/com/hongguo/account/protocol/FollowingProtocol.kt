// SPDX-License-Identifier: GPL-3.0-only
// Direct series fields from hongguo-ios and jackotom/hongguo-drama e5b66cce.
package com.hongguo.account.protocol

import okhttp3.Request
import org.json.JSONObject
import kotlin.random.Random

/** Direct follows are independent of favorites, reservations and creator albums. */
internal object FollowingProtocol {
    const val LIST = "/novel/articleapi/relation/get_user_action/v1/"
    const val ACTION = "/novel/articleapi/do_action/v1/"
    private val listId = Regex("[1-9][0-9]{7,23}")

    fun supports(id: String) = listId.matches(id) && id.toLongOrNull() != null

    fun configure(request: Request.Builder, cookie: String, device: Map<String, String>, writing: Boolean) {
        request.header("User-Agent", VendorConstants.appUa(device))
        request.header("X-Reading-Request", "${System.currentTimeMillis()}-${Random.nextInt(100_000_000, 1_000_000_000)}")
        if (writing) request.header("Accept", "application/json")
        else request.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        val pairs = cookie.split(';').associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
        passportCsrfToken(cookie)?.let { request.header("X-TT-Passport-Csrf-Token", it) }
        pairs["store-region"]?.takeIf { it.matches(Regex("[a-z]{2}(-[a-z0-9]{1,10})?")) }?.let { region ->
            request.header("X-TT-Store-Region", region)
            pairs["store-region-src"]?.takeIf { it == "uid" || it == "did" }?.let {
                request.header("X-TT-Store-Region-Src", it)
            }
        }
    }

    fun body(id: String, add: Boolean): ByteArray {
        require(supports(id))
        val context = JSONObject().put("enter_from", "MainFragmentActivity").put("previous_page", "")
            .put("page_list", "MainFragmentActivity")
        val business = JSONObject().put("book_id", 0).put("has_aigc_content", false)
            .put("modify_count", 0).put("shark_param", context)
        return JSONObject().put("action_type", if (add) 34 else 35).put("object_type", 10)
            .put("object_id", id).put("business_param", business).toString().toByteArray()
    }

    private fun invalid(): Nothing = throw AccountProtocolException("账号追更数据格式异常")

    // A malformed write response is an unknown outcome, never a confirmed rejection.
    fun validate(reply: JSONObject): JSONObject {
        fun checkCode(value: Any?) {
            val code = value?.toString()?.toIntOrNull() ?: invalid()
            if (code != 0) throw AccountProtocolException("账号追更请求被拒绝", code,
                requiresLogin = code == 1003, businessRefusal = true)
        }
        checkCode(reply.opt("code"))
        if (reply.has("error_code")) checkCode(reply.opt("error_code"))
        reply.optJSONObject("data")?.let { if (it.has("error_code")) checkCode(it.opt("error_code")) }
        return reply
    }

    /** Only a complete, unambiguous scan proves absence. Album children are not direct follows. */
    fun contains(id: String, load: (String) -> JSONObject): Boolean {
        require(supports(id))
        var cursor = "0"
        val cursors = mutableSetOf(cursor)
        val videos = mutableSetOf<String>()
        val albums = mutableSetOf<String>()
        repeat(10) {
            val data = load(cursor).optJSONObject("data") ?: invalid()
            val rows = data.optJSONArray("mix_data") ?: invalid()
            if (rows.length() > 200) invalid()
            val info = data.optJSONObject("comment_list_info") ?: invalid()
            val more = info.opt("has_more") as? Boolean ?: invalid()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: invalid()
                if (row.has("album") == row.has("video")) invalid()
                if (row.has("album")) {
                    val album = row.optJSONObject("album") ?: invalid()
                    val key = album.opt("album_id") as? String ?: invalid()
                    val children = album.optJSONArray("album_video_list") ?: invalid()
                    if (!listId.matches(key) || !albums.add(key) ||
                        (0 until children.length()).any { children.optJSONObject(it) == null }) invalid()
                } else {
                    val key = row.optJSONObject("video")?.opt("video_id") as? String ?: invalid()
                    if (!listId.matches(key) || !videos.add(key)) invalid()
                }
            }
            if (id in videos) return true
            if (!more) return false
            cursor = info.opt("cursor") as? String ?: invalid()
            if (rows.length() == 0 || cursor.isEmpty() || cursor.toByteArray().size > 2048 ||
                cursor.any { it.isISOControl() } || !cursors.add(cursor)) invalid()
        }
        throw AccountProtocolException("账号追更列表未读完")
    }
}
