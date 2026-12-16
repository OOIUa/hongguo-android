// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MobilePlayerV5Test {
    @Test fun legacyMedusaDeviceFieldsFollowTheSuppliedProfile() {
        val signer = Signer()
        val method = Signer::class.java.getDeclaredMethod("deviceProto", Map::class.java).apply { isAccessible = true }
        val fixture = AndroidPlaybackProfile.query().apply {
            put("device_id", "123")
            put("device_type", "FixturePhone")
            put("device_brand", "FixtureBrand")
            put("os_version", "13")
            put("os_api", "33")
        }
        val plaintext = String(method.invoke(signer, fixture) as ByteArray, Charsets.ISO_8859_1)
        assertTrue(plaintext.contains("FixturePhone"))
        assertTrue(plaintext.contains("FixtureBrand"))
        assertFalse(plaintext.contains("Redmi"))
        assertFalse(plaintext.contains("Xiaomi"))
    }

    @Test fun compressedSingleRequestAsksForTheSelectedEpisodeAndAllQualities() {
        val request = MobilePlayerV5.requestSingle(
            "1234", "1234567890123456789", "9876543210987654321", "synthetic", 1800000000000, null
        )
        assertTrue(request.url.startsWith(MobilePlayerV5.SINGLE_ENDPOINT + "?"))
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertFalse(request.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        for (name in listOf("x-argus", "x-ladon", "x-gorgon", "x-helios", "x-medusa")) {
            assertFalse("Missing $name", request.headers[name].isNullOrBlank())
        }
        assertEquals("1800000000", request.headers["x-khronos"])
        assertEquals(request.url.substringAfter("_rticket=").substringBefore('&'), request.headers["x-ss-req-ticket"])
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().use { it.readText() })
        assertEquals("1234", body.getString("video_id"))
        assertFalse(body.has("mixed_video_id_map"))
        val options = body.getJSONObject("biz_param")
        assertEquals(1, options.getInt("device_level"))
        assertEquals(3, options.getInt("video_platform"))
        assertTrue(options.getBoolean("need_all_video_definition"))
    }

    @Test fun legacyBatchAndSingleTabUseTheirOwnParameterFormats() {
        val request = MobilePlayerV5.request("1234", "11", "22", "fixture", 1800000000000, legacy = true)
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().use { it.readText() })
        assertTrue(request.url.startsWith(MobilePlayerV5.LEGACY_ENDPOINT + "?"))
        assertEquals("1234", body.getJSONObject("mixed_video_id_map").getJSONArray("1").getString(0))
        assertEquals("1234", body.getString("video_id"))
        assertEquals(1, body.getInt("content_type"))
        assertFalse(body.has("dr_scene"))
        assertFalse(body.getJSONObject("biz_param").has("caller_scene"))
        for (single in listOf(true, false)) {
            val tab = MobilePlayerV5.requestVideoTab("1234", "11", "22", "fixture", 1800000000000, single = single)
            val endpoint = if (single) MobilePlayerV5.SINGLE_TAB_ENDPOINT else MobilePlayerV5.TAB_ENDPOINT
            assertTrue(tab.url.startsWith(endpoint + "?"))
            val fields = tab.url.substringAfter('?').split('&')
            assertTrue("video_id=1234" in fields)
            assertTrue("need_all_video_definition=" + (if (single) "true" else "1") in fields)
            for (key in listOf("need_mp4_align", "use_os_player"))
                assertTrue(key + "=" + (if (single) "false" else "0") in fields)
        }
    }

    @Test fun preloadOnlyRequestsTheSelectedEpisodeUsingTheExistingProfileAndCompressedBody() {
        val hardware = AndroidPlaybackProfile.Hardware("Test Model", "Test Brand", "Test Manufacturer")
        val request = MobilePlayerV5.requestPreload(
            "7700000000000000001", "11", "22", "fixture", 1800000000000, "test-egdi", hardware
        )
        assertEquals("https://reading.snssdk.com/novel/player/multi_video_model/preload/v1", request.url.substringBefore('?'))
        val query = request.url.substringAfter('?')
        val expected = AndroidPlaybackProfile.query(hardware).apply {
            put("device_id", "11")
            put("iid", "22")
            put("cdid", "fixture")
            put("klink_egdi", "test-egdi")
        }
        for ((key, value) in expected) assertEquals(key, value, AndroidPlaybackProfile.queryValue(query, key))
        assertEquals(hardware.userAgent(), request.headers["User-Agent"])
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertEquals("1800000000", request.headers["x-khronos"])
        assertFalse(request.headers["x-medusa"].isNullOrBlank())
        assertFalse(request.headers["x-helios"].isNullOrBlank())
        assertFalse(request.headers.keys.any { it.equals("Cookie", ignoreCase = true) })

        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().use { it.readText() })
        assertEquals(setOf("dr_scene", "mixed_video_id_map", "biz_param"), body.keys().asSequence().toSet())
        assertEquals("preload", body.getString("dr_scene"))
        val groups = body.getJSONObject("mixed_video_id_map")
        assertEquals(1, groups.length())
        val episodes = groups.getJSONArray("1004")
        assertEquals(1, episodes.length())
        assertEquals("7700000000000000001", episodes.get(0))
        val options = body.getJSONObject("biz_param")
        assertEquals(2, options.getInt("device_level"))
        assertEquals(1024, options.getInt("video_platform"))
        assertTrue(options.getBoolean("need_all_video_definition"))
        assertFalse(options.has("caller_scene"))
    }

    @Test fun compressedModelAndSignatureUseIdenticalBytesWithoutAccountCookies() {
        val request = MobilePlayerV5.request("1234", "1234567890123456789", "9876543210987654321", "synthetic", 1800000000000)
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().readText())
        assertEquals(1, body.getJSONObject("biz_param").getInt("device_level"))
        assertEquals("1234", body.getJSONObject("mixed_video_id_map").getJSONArray("1").getString(0))
        assertEquals("player", body.getJSONObject("biz_param").getString("caller_scene"))
        assertFalse(body.has("video_id"))
        assertFalse(body.has("content_type"))
        assertEquals("player", body.getString("dr_scene"))
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals("1800000000", request.headers["x-khronos"])
        assertTrue(request.headers["x-medusa"]!!.isNotBlank())
        assertTrue(request.headers["x-helios"]!!.isNotBlank())
        assertFalse(request.headers.containsKey("Cookie"))
        assertFalse(request.headers.containsKey("x-argus"))
        assertFalse(request.headers.containsKey("x-ladon"))
        assertTrue(request.url.startsWith(MobilePlayerV5.ENDPOINT + "?"))
        assertEquals(0, Signer(mobileV5 = true).branch(request.url.substringAfter('?'), request.body, 1800000000))
    }
}
