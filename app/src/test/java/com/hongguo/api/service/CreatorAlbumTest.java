package com.hongguo.api.service;

import com.hongguo.api.util.Config;
import com.hongguo.api.util.Json;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.util.Map;

import static org.junit.Assert.*;

public class CreatorAlbumTest {
    @BeforeClass public static void initialize() {
        Config.initialize("{\"upstream\":{\"api_host\":\"example.invalid\"}}",
                new File(System.getProperty("java.io.tmpdir"), "hongguo-album-test").getAbsolutePath(),
                "1234567890123456");
    }

    private static final String SEARCH = """
            {"book_id":"800","video_data":[{"content_type":1003,"series_id":"800","album_info":{
              "album_id_str":"800","title":"合集","cover":"https://example.org/album.jpg","episode_cnt":2,
              "ugc_user_info":{"base_info":{"user_name":"作者"}},"video_detail_list":[{"series_id":"999"}]}}]}
            """;

    private static final String DETAIL = """
            {"code":0,"data":{"album_data":{"album_id":"800","episode_cnt":2,"title":"合集","series_status":1,
              "video_detail_list":[
                {"content_type":1001,"series_id_str":"9002","series_title":"下集","video_list":[{"vid":"9002","vid_index":2}]},
                {"content_type":"1001","series_id":18446744073709551615,"series_title":"上集","video_list":[{"vid":"","vid_index":1,"disable_play":0}]}
              ]}}}
            """;

    @Test public void searchUsesAlbumMetadataAndIgnoresThePreview() {
        Map<String, Object> card = Client.parseSearchCell(Json.parseObject(SEARCH));
        assertEquals("800", card.get("series_id"));
        assertEquals("合集", card.get("title"));
        assertEquals("作者", card.get("copyright"));
        assertEquals(2L, card.get("episode_cnt"));
        assertNull(card.get("vid"));
        assertNull(Client.parseSearchCell(Json.parseObject(SEARCH.replace("1003", "1001"))));
        assertNull(Client.parseSearchCell(Json.parseObject(SEARCH.replace("\"album_id_str\":\"800\"", "\"album_id_str\":\"801\""))));
    }

    @Test public void completeCatalogueUsesOrderedChildVideoIds() {
        Map<String, Object> detail = Client.parseAlbumResponse("800", Json.parseObject(DETAIL));
        assertEquals(1003, Json.optObj(detail.get("meta")).get("content_type"));
        var episodes = Json.optArr(detail.get("episodes"));
        assertEquals(2, episodes.size());
        assertEquals(1001, Json.optObj(episodes.get(0)).get("content_type"));
        assertEquals("18446744073709551615", Json.optObj(episodes.get(0)).get("vid"));
        assertEquals("上集", Json.optObj(episodes.get(0)).get("title"));
        assertEquals("9002", Json.optObj(episodes.get(1)).get("vid"));
    }

    @Test public void ordinaryRowsCannotOptIntoAlbumPlayback() {
        var ordinary = Client.parseEpisodeDetail("800", Json.parseObject("""
                {"content_type":1001,"video_list":[{"vid":"77","vid_index":1,"content_type":1001}]}
                """));
        assertFalse(Json.optObj(ordinary.get("meta")).containsKey("content_type"));
        assertFalse(Json.optObj(Json.optArr(ordinary.get("episodes")).get(0)).containsKey("content_type"));
    }

    @Test public void incompleteInconsistentOrRestrictedAlbumsAreNeverAccepted() {
        assertNull(CreatorAlbum.videoData("801", Json.parseObject(DETAIL)));
        for (String invalid : new String[] {
                DETAIL.replace("\"episode_cnt\":2", "\"episode_cnt\":3"),
                DETAIL.replace("\"data\":{", "\"data\":{\"has_more\":true,"),
                DETAIL.replace("1001", "1003"),
                DETAIL.replace("18446744073709551615", "9002"),
                DETAIL.replace("\"vid_index\":2", "\"vid_index\":1"),
                DETAIL.replace("\"vid\":\"9002\"", "\"vid\":\"9999\""),
                DETAIL.replace("\"vid\":\"9002\"", "\"series_id\":\"9999\",\"vid\":\"9002\""),
                DETAIL.replace("\"code\":0", "\"code\":429"),
                DETAIL.replace("\"disable_play\":0", "\"disable_play\":1")
        }) {
            assertNull(CreatorAlbum.videoData("800", Json.parseObject(invalid)));
        }
    }
}
