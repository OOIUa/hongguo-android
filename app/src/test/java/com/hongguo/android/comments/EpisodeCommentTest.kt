package com.hongguo.android.comments

import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.parseObject
import com.hongguo.api.service.PlaybackDevice
import java.io.IOException
import java.security.MessageDigest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeCommentTest {
    private val seriesId = "7000000000000000001"
    private val episodeId = "7000000000000000002"
    private val otherEpisode = "7000000000000000003"
    private val commentId = "18446744073709551615"
    private val identity = PlaybackDevice.Identity("7000000000000000004", "7000000000000000005", "device-context", "install_id=7000000000000000005", "token-context")
    private val credentials = AccountCredentials("sessionid=test-session", identity.deviceId, identity.iid,
        mapOf("cdid" to identity.cdid, "klink_egdi" to identity.egdi), "install_id=old; store-region=cn")

    @Test fun readPreservesExactIdsAndOpaqueCursorAndHandlesZeroBookPlaceholder() {
        val cursor = "{\"session_id\":\"comment-thread\",\"offset\":20}"
        val root = parseObject(listResponse(comment(book = "0"), cursor = cursor, hasMore = true))

        val page = EpisodeCommentProtocol.page(root, seriesId, episodeId, null)

        assertEquals(listOf(EpisodeComment(commentId, "观众🍎", "https://p3.example/avatar.webp", "好看[捂脸]", 1_700_000_000_000L, 3)), page.comments)
        assertEquals(cursor, page.nextCursor)
        val request = JSONObject(EpisodeCommentProtocol.listBody(seriesId, episodeId, cursor).decodeToString())
        assertEquals(cursor, request.getString("cursor"))
        assertEquals(episodeId, request.getString("group_id"))
        assertEquals(seriesId, request.getJSONObject("business_param").getString("book_id"))
        assertEquals(4, request.getInt("comment_type"))
        assertThrows(AccountProtocolException::class.java) { EpisodeCommentProtocol.page(root, seriesId, episodeId, cursor) }
        assertThrows(AccountProtocolException::class.java) {
            EpisodeCommentProtocol.page(root, seriesId, episodeId, "{\"session_id\":\"comment-thread\",\"offset\":21}")
        }
    }

    @Test fun wrongEpisodeDoesNotAppearAndMalformedSendDoesNotInventSuccess() {
        assertThrows(AccountProtocolException::class.java) {
            EpisodeCommentProtocol.page(parseObject(listResponse(comment(episode = otherEpisode))), seriesId, episodeId, null)
        }
        assertThrows(AccountProtocolException::class.java) {
            EpisodeCommentProtocol.page(parseObject(listResponse(comment(book = otherEpisode, episode = "0"))), seriesId, episodeId, null)
        }
        val sent = EpisodeCommentProtocol.postedComment(parseObject("""{"code":0,"data":{"comment":${comment(book = "\"0\"")}}}"""), seriesId, episodeId)
        assertEquals(commentId, sent?.id)
        for (foreign in listOf(comment(book = otherEpisode), comment(episode = otherEpisode))) {
            val result = parseObject("""{"code":0,"data":{"comment":$foreign}}""")
            assertNull(EpisodeCommentProtocol.postedComment(result, seriesId, episodeId))
        }
        assertNull(EpisodeCommentProtocol.postedComment(JSONObject("""{"code":0,"data":{}}"""), seriesId, episodeId))
        assertThrows(EpisodeCommentSendUnconfirmedException::class.java) {
            EpisodeCommentProtocol.postedComment(JSONObject("""{"code":false}"""), seriesId, episodeId)
        }
        val expired = assertThrows(AccountProtocolException::class.java) {
            EpisodeCommentProtocol.postedComment(JSONObject("""{"code":103006}"""), seriesId, episodeId)
        }
        assertTrue(expired.requiresLogin)
        assertThrows(IllegalArgumentException::class.java) {
            EpisodeCommentProtocol.sendBody(seriesId, episodeId, "😀".repeat(EpisodeCommentProtocol.MAX_TEXT_LENGTH + 1))
        }
    }

    @Test fun mixedPageKeepsOnlyExactEpisodeRowsWithAnyBookMetadataAndPreservesCursor() {
        val exactEpisode = "18446744073709551613"
        val adjacentForeignEpisode = "18446744073709551612"
        val fallbackId = "18446744073709551614"
        val cursor = "opaque-mixed-page"
        val root = parseObject(listResponse(
            comment(episode = adjacentForeignEpisode),
            comment(episode = "0", id = "9000000000000000001"),
            comment(book = otherEpisode, episode = exactEpisode),
            comment(book = "0", episode = "null", rootGroup = exactEpisode, id = fallbackId),
            comment(episode = exactEpisode, rootGroup = adjacentForeignEpisode, id = "9000000000000000002"),
            cursor = cursor, hasMore = true,
        ))

        val page = EpisodeCommentProtocol.page(root, seriesId, exactEpisode, null)

        assertEquals(listOf(commentId, fallbackId), page.comments.map(EpisodeComment::id))
        assertEquals(cursor, page.nextCursor)
    }

    @Test fun ignoresUnrenderableConflictsButRejectsRenderableConflictsWithoutAnExactEpisode() {
        val unspecified = comment(episode = "0")
        val root = parseObject(listResponse(
            comment(episode = otherEpisode, status = 2),
            comment(episode = otherEpisode, id = "\"invalid-id\""),
            comment(episode = otherEpisode, text = " "),
            unspecified,
        ))
        val page = EpisodeCommentProtocol.page(root, seriesId, episodeId, null)
        assertEquals(listOf(commentId), page.comments.map(EpisodeComment::id))

        val foreign = comment(episode = otherEpisode, id = "9000000000000000001")
        val conflict = assertThrows(AccountProtocolException::class.java) {
            EpisodeCommentProtocol.page(parseObject(listResponse(unspecified, foreign)), seriesId, episodeId, null)
        }
        assertEquals("评论结果与当前分集不一致，请刷新评论。", conflict.message)
    }

    @Test fun registeredGuestAndSignedInSendUseSameWireBodyAndNeverRetry() {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = checkNotNull(request.body)
            val payload = Buffer().apply { body.writeTo(this) }.readByteArray()
            val json = JSONObject(payload.decodeToString())
            val md5 = MessageDigest.getInstance("MD5").digest(payload).joinToString("") { "%02X".format(it) }
            assertTrue(body.isOneShot())
            assertEquals(EpisodeCommentProtocol.HOST, request.url.host)
            assertEquals(md5, request.header("x-ss-stub"))
            assertEquals(request.url.queryParameter("_rticket"), request.header("x-ss-req-ticket"))
            assertEquals("18", request.header("Server-Channel"))
            assertEquals("4", request.header("Comment-Source"))
            assertEquals(episodeId, json.getString("group_id"))
            listOf("x-argus", "x-ladon", "x-gorgon", "x-helios", "x-medusa").forEach { assertNotNull(request.header(it)) }
            calls++
            if (calls == 1) {
                assertEquals(EpisodeCommentProtocol.listPath(episodeId), request.url.encodedPath)
                assertEquals(identity.cookie, request.header("Cookie"))
                assertFalse(request.header("Cookie").orEmpty().contains("sessionid"))
                response(request, listResponse(comment()))
            } else {
                assertEquals(EpisodeCommentProtocol.SEND_PATH, request.url.encodedPath)
                assertTrue(request.header("Cookie").orEmpty().contains("sessionid=test-session"))
                assertTrue(request.header("Cookie").orEmpty().contains("install_id=${identity.iid}"))
                assertEquals("好看", json.getString("text"))
                assertEquals(4, json.getInt("data_type"))
                assertEquals(0, json.getJSONArray("image_data").length())
                throw IOException("test disconnect after send")
            }
        }.build()
        val client = EpisodeCommentClient(http, { identity }, now = { 1_790_000_000_000L })

        assertEquals(commentId, client.page(seriesId, episodeId, null, null) {}.comments.single().id)
        assertThrows(EpisodeCommentSendUnconfirmedException::class.java) {
            client.send(seriesId, episodeId, " 好看 ", credentials) {}
        }
        assertEquals(2, calls)
    }

    private fun comment(book: String = seriesId, episode: String = episodeId, id: String = commentId,
                        status: Int = 1, text: String = "好看[捂脸]", rootGroup: String? = null): String {
        val group = rootGroup?.let { "\"group_id\":$it," }.orEmpty()
        return """{
        $group "comment_id":$id, "common":{"group_id":$episode,"status":$status,"create_timestamp":1700000000,
            "content":{"text":${JSONObject.quote(text)}},"user_info":{"base_info":{"user_name":"观众🍎",
            "expand_user_avatar":{"url_list":["file:///invalid", "//p3.example/avatar.webp"]}}}},
        "expand":{"book_id":$book},"stat":{"digg_count":3}}"""
    }

    private fun listResponse(vararg rows: String, cursor: String = "", hasMore: Boolean = false) = """{
        "code":0,"data":{"common_list_info":{"has_more":$hasMore,"cursor":${JSONObject.quote(cursor)}},
        "data_list":[${rows.joinToString(",") { """{"comment":$it}""" }}]}}"""

    private fun response(request: Request, text: String) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        .code(200).message("OK").body(text.toResponseBody("application/json".toMediaType())).build()
}
