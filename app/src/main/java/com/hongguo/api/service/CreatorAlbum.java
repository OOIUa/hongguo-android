package com.hongguo.api.service;

import com.hongguo.api.util.Json;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A 1003 card identifies a collection. Only its 1001 children identify individual videos. */
final class CreatorAlbum {
    private CreatorAlbum() {}

    static boolean isAlbum(Map<String, Object> video) {
        return video != null && "1003".equals(Json.optStr(video.get("content_type")));
    }

    private static String id(Map<String, Object> value, String key) {
        String exact = Json.optStr(value.get(key + "_str"));
        String raw = Json.optStr(value.get(key));
        if (exact.isEmpty()) exact = raw;
        if (!raw.isEmpty() && !raw.equals(exact)) return "";
        return exact.matches("[1-9][0-9]{0,29}") ? exact : "";
    }

    private static boolean unavailable(Map<String, Object> row) {
        return Json.optBool(row.get("disable_play"), false) || Json.optBool(row.get("is_private"), false);
    }

    static boolean matches(String sid, Map<String, Object> video) {
        return !unavailable(video) && ((!video.containsKey("series_id") && !video.containsKey("series_id_str"))
                || sid.equals(id(video, "series_id")));
    }

    private static String author(Map<String, Object> album) {
        Map<String, Object> user = Json.optObj(album.get("ugc_user_info"));
        Map<String, Object> base = user == null ? null : Json.optObj(user.get("base_info"));
        return base == null ? "" : Json.optStr(base.get("user_name")).trim();
    }

    // Search embeds only a single preview, even for a complete multi-episode album.
    static Map<String, Object> searchCard(String sid, Map<String, Object> video) {
        Map<String, Object> album = Json.optObj(video.get("album_info"));
        if (album == null || unavailable(album) || !matches(sid, video) || !sid.equals(id(album, "album_id"))) return null;
        long count = Json.optLong(album.get("episode_cnt"), 0);
        String title = Json.optStr(album.get("title")).replaceAll("<[^>]+>", "").trim();
        if (count <= 0 || count > Integer.MAX_VALUE || title.isEmpty()) return null;
        Map<String, Object> result = Json.obj();
        result.put("series_id", sid);
        result.put("title", title);
        result.put("cover", Json.optStr(album.get("cover")));
        result.put("abstract", Json.optStr(album.get("intro")).replaceAll("<[^>]+>", "").trim());
        result.put("episode_cnt", count);
        result.put("copyright", author(album));
        return result;
    }

    static Map<String, Object> request(String sid) {
        Map<String, Object> body = Json.obj();
        body.put("album_id", sid);
        body.put("series_ids", Json.arr());
        body.put("need_video_detail_info", true);
        Map<String, Object> biz = Json.obj();
        biz.put("video_platform", 3);
        body.put("biz_param", biz);
        return body;
    }

    /** Normalize only a complete, unambiguous catalogue into the standard episode parser's input. */
    static Map<String, Object> videoData(String sid, Map<String, Object> response) {
        if (response == null || Json.optInt(response.get("code"), 0) != 0) return null;
        Map<String, Object> data = Json.optObj(response.get("data"));
        Map<String, Object> album = data == null ? null : Json.optObj(data.get("album_data"));
        if (album == null || !sid.equals(id(album, "album_id")) || unavailable(album)
                || Json.optBool(data.get("has_more"), false) || Json.optBool(album.get("has_more"), false)) return null;
        List<Object> rows = Json.optArr(album.get("video_detail_list"));
        if (rows.isEmpty() || rows.size() != Json.optLong(album.get("episode_cnt"), 0)) return null;
        List<Object> episodes = Json.arr();
        Set<String> ids = new HashSet<>();
        Set<Long> indices = new HashSet<>();
        for (Object value : rows) {
            Map<String, Object> row = Json.optObj(value);
            if (row == null || !"1001".equals(Json.optStr(row.get("content_type"))) || unavailable(row)) return null;
            String child = id(row, "series_id");
            List<Object> videos = Json.optArr(row.get("video_list"));
            if (child.isEmpty() || child.equals(sid) || !ids.add(child) || videos.size() != 1) return null;
            Map<String, Object> video = Json.optObj(videos.get(0));
            if (video == null || !matches(child, video)) return null;
            long index = Json.optLong(video.get("vid_index"), 0);
            if (index < 1 || index > rows.size() || !indices.add(index)) return null;
            // Album entries have a blank vid. The same child's individual detail uses its series ID.
            String vid = Json.optStr(video.get("vid"));
            if (!vid.isEmpty() && !child.equals(vid)) return null;
            Map<String, Object> episode = Json.obj();
            episode.putAll(video);
            episode.put("vid", child);
            episode.put("title", Json.optStr(row.get("series_title")));
            episodes.add(episode);
        }
        Map<String, Object> result = Json.obj();
        result.put("series_title", album.get("title"));
        result.put("series_cover", album.get("cover"));
        result.put("series_intro", album.get("intro"));
        result.put("series_status", album.get("series_status"));
        result.put("series_play_cnt", album.get("play_cnt"));
        result.put("followed_cnt", album.get("followed_cnt"));
        result.put("copyright", author(album));
        result.put("video_list", episodes);
        return result;
    }
}
