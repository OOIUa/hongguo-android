// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals

/** Check the digest before decompression and preserve raw JSON number/string types. */
internal fun RecordedRequest.readGzipWrite(path: String): JSONObject {
    assertEquals("POST", method)
    assertEquals(path, requestUrl!!.encodedPath)
    assertEquals("application/json", getHeader("Content-Type")?.substringBefore(';'))
    assertEquals("gzip", getHeader("Content-Encoding"))
    val wire = body.readByteArray()
    val digest = MessageDigest.getInstance("MD5").digest(wire).joinToString("") { "%02X".format(it.toInt() and 255) }
    assertEquals(digest, getHeader("x-ss-stub"))
    return JSONObject(GZIPInputStream(wire.inputStream()).bufferedReader().use { it.readText() })
}
