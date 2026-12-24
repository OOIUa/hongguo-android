// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service

import com.hongguo.account.protocol.GuessFeedClient
import com.hongguo.android.*
import com.hongguo.api.util.Config
import com.hongguo.api.util.Json
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

class CreatorAlbumEpisodeTest {
    @Before fun initialize() {
        Config.initialize("""{"upstream":{"api_host":"example.invalid"}}""",
            File(System.getProperty("java.io.tmpdir"), "hongguo-album-test").absolutePath, "1234567890123456")
    }

    private val card = DramaCard("800", "测试合集", "", 2, "")
    private val album = """
        {"code":0,"data":{"album_data":{"album_id":"800","episode_cnt":2,"title":"测试合集",
         "video_detail_list":[
          {"content_type":1001,"series_id_str":"901","video_list":[{"vid":"","vid_index":1}]},
          {"content_type":1001,"series_id_str":"902","video_list":[{"vid":"902","vid_index":2}]}
         ]}}}
    """

    @Test fun fullCataloguePreservesParentAndChildThroughPreviewAndDownloadResume() {
        val result = Client.parseAlbumResponse(card.id, Json.parseObject(album))
        val detail = DramaRepository().detail(card, result)
        assertEquals(card.id, detail.id)
        assertEquals(listOf("901", "902"), detail.episodes.map { it.id })
        assertTrue(detail.episodes.all { it.albumId == card.id })
        assertTrue(detail.followCard().firstEpisodeVid.isEmpty())
        assertEquals("800", previewEpisode(detail, null).albumId)
        val resume = LibraryEntry(card, "902", 2, 1200)
        assertEquals(detail.episodes.last(), previewEpisode(detail, resume))
        val tasks = detail.episodes.map { episode ->
            OfflineDownload(episode.id, detail, episode, DownloadState.QUEUED,
                fileName = "第${episode.index}集.mp4", format = DownloadFormat.MP4, quality = "720p")
        }
        val index = DownloadIndex.encode(tasks, DownloadSettings())
        val restored = DownloadIndex.downloads(JSONObject(index.toString()))
        assertEquals(detail.episodes, restored.map { it.episode })
        assertTrue(restored.all { it.series.id == card.id && it.quality == "720p" })
        assertThrows(IllegalArgumentException::class.java) { restored.first().episode.checkSeries("801") }
        assertThrows(IOException::class.java) { DramaRepository().detail(card.copy(id = "801"), result) }
    }

    @Test fun ordinaryEpisodesKeepTheirDefaultRouteAndLegacyDownloadFormat() {
        val result = Client.parseEpisodeDetail(card.id, Json.parseObject("""
            {"video_list":[{"vid_index":1,"vid":"901","content_type":1001}]}
        """))
        val detail = DramaRepository().detail(card, result)
        val episode = detail.episodes.single()
        assertTrue(episode.albumId.isEmpty())
        assertEquals("901", detail.followCard().firstEpisodeVid)
        val row = OfflineDownload("id", detail, episode, DownloadState.QUEUED,
            fileName = "1.mp4", format = DownloadFormat.MP4)
        val encoded = DownloadIndex.encode(listOf(row), DownloadSettings())
        assertFalse(encoded.toString().contains("albumId"))
        assertEquals(episode, DownloadIndex.downloads(encoded).single().episode)
    }

    @Test fun feedNeverShortcutPlaysAnAlbumPreview() {
        fun first(type: Int) = GuessFeedClient.parse(JSONObject("""
            {"code":0,"data":{"tab_item":[{"tab_type":16,"cell_data":[{"cell_name":"猜你喜欢",
            "use_recommend":true,"cell_data":[{"video_data":[{"content_type":$type,
            "video_detail":{"series_id":"7698294694886788121","series_title":"测试",
            "video_list":[{"vid":"7700000000000000001","vid_index":1}]}}]}]}]}]}}
        """)).items.single().firstEpisodeVid
        assertEquals("", first(1003))
        assertEquals("7700000000000000001", first(1004))
    }
}
