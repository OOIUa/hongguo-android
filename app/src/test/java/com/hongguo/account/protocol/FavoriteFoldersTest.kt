// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import java.io.IOException
import java.io.InterruptedIOException
import java.util.zip.GZIPInputStream
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FavoriteFoldersTest {
    private val folderId = "9123456789012345678"
    private val seriesId = "7702763145030290457"
    private val owner = "7000000000000000001"
    private val members = (101..123).map { it.toString() }
    private val shelf = (listOf(seriesId, "72", "73", "74", "75") + members).map { CloudFavorite(Series(it, "作品"), 0) }
    private val requests = mutableListOf<Pair<String, JSONObject>>()

    private fun read(vararg pages: String) = FavoriteFolderReader(owner, shelf) { path, body ->
        requests.add(path to body)
        val text = pages.getOrNull(requests.lastIndex) ?: error("Unexpected read $path")
        JSONObject(text)
    }.read()

    // Sanitized shape observed in 7.4.9.32. The directory has no items array for this empty folder.
    @Test fun emptyFolderIsNotAPartialPreviewOrAMissingDirectory() {
        val actual = read("""{"data":{"folder_count":1,"has_more":false,"next_offset":0,"folders":[
            {"folder_id":$folderId,"folder_name":"周末","item_count":0,"has_all_items":false,
             "has_more":false,"next_offset":0,"items":null}]}}""")
        assertEquals(listOf(FavoriteFolder(folderId, "周末", emptySet())), actual)
        assertEquals(1, requests.size)
    }

    @Test fun compressedListAndDetailUseTheVerifiedOwnerAndExactLongFolderId() {
        val server = MockWebServer()
        val http = OkHttpClient()
        try {
            server.start()
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"folder_count":1,"folders":[
                {"folder_id":$folderId,"folder_name":"周末","item_count":1,"has_all_items":false}]}}"""))
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"folder_id":$folderId,
                "has_more":false,"next_offset":0,"items":[{"item_id":"$seriesId","book_type":2}],"item_count":1}}"""))
            val client = CloudAccountClient(http, server.url("/"), server.url("/service/2/device_register/"))
            val credentials = AccountCredentials("sessionid=fixture", "7100000000000000001", "7200000000000000001")
            val rows = client.favoriteFolders(credentials, owner, shelf)
            assertEquals(listOf(FavoriteFolder(folderId, "周末", setOf(seriesId))), rows)
            assertEquals(2, server.requestCount)
            fun payload(operation: String): JSONObject {
                val req = server.takeRequest()
                assertEquals("POST", req.method)
                assertEquals("/reading/distribution/bookshelf_folder/$operation/v1/", req.requestUrl!!.encodedPath)
                assertEquals("gzip", req.getHeader("Content-Encoding"))
                return JSONObject(GZIPInputStream(req.body.inputStream()).bufferedReader().use { it.readText() })
            }
            val directory = payload("list")
            assertEquals(-1, directory.getInt("count"))
            assertEquals(-1, directory.getInt("preview_items_limit"))
            assertEquals(0, directory.getInt("offset"))
            assertFalse(directory.getBoolean("has_detail"))
            assertFalse(directory.has("target_id"))
            val detail = payload("detail")
            assertEquals(folderId.toLong(), detail.get("folder_id"))
            assertEquals(owner, detail.get("target_id"))
            assertEquals(-1, detail.getInt("limit"))
            assertEquals(0, detail.getInt("offset"))
            assertFalse(detail.getBoolean("has_detail"))
        } finally {
            server.shutdown()
            http.dispatcher.executorService.shutdownNow()
            http.connectionPool.evictAll()
        }
    }

    @Test fun directoryAndDetailsFollowServerOffsetsAndGoBeyondFourPreviewItems() {
        val rows = read(
            """{"data":{"folder_count":2,"folders":[{"folder_id":12,"folder_name":"13","item_count":5,
                "items":[{"item_id":"72"},{"item_id":"73"},{"item_id":"74"},{"item_id":"75"}]}],"has_more":true,"next_offset":31}}""",
            """{"data":{"folder_count":2,"folders":[{"folder_id":13,"folder_name":"13","item_count":0}]}}""",
            """{"data":{"folder_id":12,"item_count":5,"items":[{"item_id":"72"},{"item_id":"73"}],"has_more":true,"next_offset":44}}""",
            """{"data":{"folder_id":"12","item_count":5,"items":[{"item_id":"74"},{"item_id":"75"},{"item_id":"$seriesId"}],"has_more":false}}"""
        )
        assertEquals(setOf(seriesId, "72", "73", "74", "75"), rows[0].seriesIds)
        assertFalse(rows[0].partial)
        assertTrue(rows[1].seriesIds.isEmpty())
        assertEquals(listOf(0, 31, 0, 44), requests.map { it.second.getInt("offset") })
        assertEquals(20, requests[1].second.getInt("count"))
        assertEquals(20, requests[3].second.getInt("limit"))
        assertTrue(requests[3].second.getBoolean("has_detail"))
    }

    // The lightweight list and detail can contain all 23 IDs even with has_all_items=false.
    private fun folder(ids: List<String>, detailed: Boolean = false, next: Int = 0): String {
        val items = ids.joinToString { id ->
            val video = if (detailed) ""","video_detail":{"video_data":{"series_id":"$id"}}""" else ""
            """{"item_id":"$id","book_type":2$video}"""
        }
        return """{"folder_id":12,"folder_name":"周末","item_count":23,"has_all_items":false,
            "has_more":${next > 0},"next_offset":$next,"items":[$items]}"""
    }

    private fun directory(ids: List<String>) = """{"data":{"folder_count":2,"has_more":false,"next_offset":0,
        "folders":[${folder(ids)},{"folder_id":13,"folder_name":"空夹","item_count":0,"items":null}]}}"""

    @Test fun fullLightweightDirectoryKeepsEmptyFolderAndSkipsDetail() {
        assertEquals(listOf(FavoriteFolder("12", "周末", members.toSet()), FavoriteFolder("13", "空夹", emptySet())),
            read(directory(members)))
        assertEquals(1, requests.size)
        assertEquals(-1, requests.single().second.getInt("count"))
    }

    @Test fun fourItemPreviewNeedsOnlyOneCompleteLightweightDetail() {
        val rows = read(directory(members.take(4)), """{"data":${folder(members)}}""")
        assertEquals(FavoriteFolder("12", "周末", members.toSet()), rows.first())
        assertEquals(2, requests.size)
        assertEquals(-1, requests.last().second.getInt("limit"))
        assertFalse(requests.last().second.getBoolean("has_detail"))
    }

    @Test fun completeDirectoryWithAnOffShelfIdNeedsNoExtraReadOrCachedMembers() {
        val visible = members.dropLast(1)
        val folder = read(directory(visible + "404")).first()
        assertEquals(FavoriteFolder("12", "周末", visible.toSet(), partial = true), folder)
        assertEquals(1, requests.size)
    }

    @Test fun malformedPreviewOnlyTriggersARefreshOfTheAffectedFolder() {
        val rows = read(directory(members.dropLast(1) + "bad"), """{"data":${folder(members)}}""")
        assertEquals(FavoriteFolder("12", "周末", members.toSet()), rows.first())
        assertEquals(FavoriteFolder("13", "空夹", emptySet()), rows.last())
        assertEquals(2, requests.size)
    }

    private fun readPaged(lastPage: List<String>) = read(
        directory(members.take(4)),
        // 72 is still on the shelf but no longer in the folder when pagination restarts.
        """{"data":${folder(members.take(3) + "72")}}""",
        """{"data":${folder(members.take(20), detailed = true, next = 20)}}""",
        """{"data":${folder(lastPage, detailed = true)}}"""
    ).first()

    @Test fun fullPagesReplaceStaleLightweightMembershipAndFollowOffsetTwenty() {
        assertEquals(FavoriteFolder("12", "周末", members.toSet()), readPaged(members.drop(20)))
        val details = requests.drop(1).map { it.second }
        assertEquals(listOf(0, 0, 20), details.map { it.getInt("offset") })
        assertEquals(listOf(-1, 20, 20), details.map { it.getInt("limit") })
        assertEquals(listOf(false, true, true), details.map { it.getBoolean("has_detail") })
    }

    @Test fun shortOrOverlappingFinalPageCannotReplaceCachedMembership() {
        for (lastPage in listOf(emptyList(), members.takeLast(2), members.takeLast(2) + members.first())) {
            requests.clear()
            val row = readPaged(lastPage)
            assertTrue(row.partial)
            assertTrue(row.detailUnavailable)
            assertFalse("72" in row.seriesIds)
        }
    }

    @Test fun changedCountDuringPaginationCannotConfirmADeletion() {
        val rows = read(
            directory(members.take(4)),
            """{"data":${folder(members.take(20), next = 20)}}""",
            """{"data":{"folder_id":12,"item_count":0,"items":[],"has_more":false}}"""
        )
        assertTrue(rows.first().detailUnavailable)
        assertEquals(members.take(20).toSet(), rows.first().seriesIds)
    }

    @Test fun summaryOnlyDetailFallsBackToFirstFullPageAndHandlesEmptyDetail() {
        val rows = read(
            """{"data":{"folders":[{"folder_id":12,"folder_name":"周末","item_count":2}]}}""",
            """{"data":{"folder_id":12,"has_all_items":false,"item_count":2}}""",
            """{"data":{"folder_id":12,"has_all_items":false,"has_more":false,"next_offset":0,"item_count":0,"items":[]}}"""
        )
        assertEquals(FavoriteFolder("12", "周末", emptySet()), rows.single())
        assertEquals(0, requests.last().second.getInt("offset"))
        assertTrue(requests.last().second.getBoolean("has_detail"))
    }

    @Test fun postOrUnrelatedIdsNeverAddAnEntryToTheShelf() {
        val rows = read(
            """{"data":{"folders":[{"folder_id":12,"folder_name":"周末","item_count":3}]}}""",
            """{"data":{"folder_id":12,"item_count":3,"has_all_items":true,"items":[
                {"item_id":"72","post_detail":{}},{"item_id":"73","video_detail":{}},{"item_id":"404"}]}}"""
        )
        assertEquals(setOf("73"), rows.single().seriesIds)
        assertTrue(rows.single().partial)
        assertFalse(rows.single().detailUnavailable)
    }

    @Test fun failedDetailWrongFolderAndRepeatedOffsetDoNotReplaceOtherGroups() {
        val rows = read(
            """{"data":{"folders":[{"folder_id":1,"folder_name":"甲","item_count":3},
                {"folder_id":2,"folder_name":"乙","item_count":2},{"folder_id":3,"folder_name":"丙","item_count":0}]}}""",
            """{"data":{"folder_id":2,"items":[{"item_id":"72"}]}}""",
            """{"data":{"folder_id":2,"items":[{"item_id":"75"}],"has_more":true,"next_offset":0}}"""
        )
        assertTrue(rows[0].seriesIds.isEmpty())
        assertTrue(rows[0].detailUnavailable)
        assertEquals(setOf("75"), rows[1].seriesIds)
        assertTrue(rows[1].detailUnavailable)
        assertFalse(rows[2].partial)
        assertEquals(3, requests.size)
    }

    @Test fun incompleteDirectoryCannotClearCacheAndCancellationPropagates() {
        for (data in listOf("null", "{}", """{"folders":[{}]}""", """{"folders":[],"folder_count":1}""",
            """{"folders":[],"has_more":true,"next_offset":0}""")) {
            requests.clear()
            assertThrows(IOException::class.java) { read("""{"data":$data}""") }
        }
        assertThrows(InterruptedIOException::class.java) {
            FavoriteFolderReader(owner, shelf) { path, _ ->
                if (path.contains("/detail/")) throw InterruptedIOException()
                JSONObject("""{"data":{"folders":[{"folder_id":1,"folder_name":"周末","item_count":3}]}}""")
            }.read()
        }
    }
}
