// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class InternationalSmsTest {
    @Test fun regionMaximumControlsGroupingWithoutDroppingLeadingZeros() {
        val examples = mapOf(
            "+886 912345678" to "+886912 3456 78",
            "+886 0912345678" to "+886091 2345 678",
            "+852 61234567" to "+8526123 4567",
            "+81 09012345678" to "+81090 1234 5678",
            "+82 10123456" to "+82101 2345 6",
            "+62 8123456789012" to "+62812 345 678 901 2",
            "+971 501234567" to "+971501 234 567",
        )
        for ((number, wire) in examples) {
            assertEquals(wire, InternationalSms.wirePhone(PhoneLogin.parse(number)))
        }
        assertEquals("+63 91****67", PhoneLogin.mask(PhoneLogin.parse("+63 9123467")))
    }

    @Test fun invalidInputsAreRejectedBeforeDeviceRegistration() {
        for (invalid in listOf("+886 91234567", "+886 886912345678", "+852 123456789", "+00 12345678",
            "+886 9123x5678", "+354 1234567890123", "12345678901")) {
            assertThrows(IllegalArgumentException::class.java) { PhoneLogin.parse(invalid) }
        }
        assertEquals("+354 7654321", PhoneLogin.parse("+354 7654321"))
    }

    @Test fun matchesIndependentInternationalSignatureFixtures() {
        // Synthetic vectors from aston314/hongguo-tv's passport-international-v124.json.
        assertEquals("84046745400107befaaa090287763014e58993aa0d31128cabba", InternationalSms.gorgon(
            "aid=8662&_rticket=1700000000123", "mobile=2e3d3037333437362531303332&mix_mode=1".toByteArray(),
            1700000000, 17767))
        assertEquals("8404ffff4001c2bd97403d84840808fb85d22a58a82f5df7c697", InternationalSms.gorgon(
            "aid=8662&iid=7000000000000000002", "code=343736313033&mobile=2e3d333334373625313033323d".toByteArray(),
            1791994999, 65535))
    }

    @Test fun signatureAndRegistrationUseOnlyTheFinalQueryAndSingleUseForm() {
        val registered = DeviceRegister.Registered("7100000000000000001", "7200000000000000001",
            device = mapOf("device_type" to "Test Model", "openudid" to "fixture", "clientudid" to "private"),
            cookies = mapOf("store-region" to "tw", "sessionid" to "private", "install_id" to "stale"))
        val request = InternationalSms.request("https://localhost/passport/mobile/send_code/v1/".toHttpUrl(),
            registered, "+886 912345678", null, 1700000000123L)
        val query = request.url.encodedQuery!!
        val body = Buffer().also { request.body!!.writeTo(it) }.readByteArray()
        assertTrue(request.body!!.isOneShot())
        assertTrue(query.contains("device_type=Test+Model"))
        assertTrue(query.contains("resolution=1280%2A2772"))
        assertFalse(query.contains("private"))
        assertEquals("install_id=${registered.installId}; store-region=tw", request.header("Cookie"))
        assertEquals("tw", request.header("X-Tt-Store-Region"))
        assertEquals("73532", request.url.queryParameter("version_code"))
        assertTrue(request.header("User-Agent")!!.startsWith("com.phoenix.read/73532 "))
        assertTrue(request.header("User-Agent")!!.contains("Test Model"))
        assertEquals(2, Signer().branch(query, body, 1700000000))
        assertEquals(request.url.queryParameter("_rticket"), request.header("X-SS-Req-Ticket"))
        assertEquals("APFTZQ==", request.header("X-Argus"))
        assertEquals("ZVPxAA==", request.header("X-Ladon"))
        assertEquals(digest("MD5", body).hex().uppercase(), request.header("X-SS-STUB"))
        val signature = request.header("X-Gorgon")!!
        val nonce = hex(signature).i32(2, little = true) and 0xffff
        assertEquals(InternationalSms.gorgon(query, body, 1700000000, nonce), signature)
    }
}
