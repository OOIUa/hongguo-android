// SPDX-License-Identifier: GPL-3.0-only
// Playback signing adapted from N3urda/hongguoTV 6672b55 (2026-11-16).
// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

internal fun Byte.u() = toInt() and 255

internal fun hex(value: String): ByteArray {
    require(value.length % 2 == 0)
    return ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it.u()) }

internal fun decode64(s: String): ByteArray {
    val normalized = buildString(s.length) {
        for (c in s) {
            if (!c.isWhitespace()) append(when (c) { '-' -> '+'; '_' -> '/'; else -> c })
        }
    }
    require(normalized.length % 4 != 1) { "Invalid Base64 length" }
    return Base64.getDecoder().decode(normalized.padEnd((normalized.length + 3) / 4 * 4, '='))
}

internal fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)

internal fun le32(n: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()

internal fun be32(n: Int) = ByteBuffer.allocate(4).putInt(n).array()

internal fun le64(n: Long) =
    ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n).array()

internal fun ByteArray.i32(at: Int, little: Boolean = false) =
    ByteBuffer.wrap(this, at, 4)
        .order(if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        .int

internal fun ByteArray.u32(at: Int) = i32(at).toLong() and 0xffffffffL

internal fun ByteArray.i64(at: Int, little: Boolean = false) =
    ByteBuffer.wrap(this, at, 8)
        .order(if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        .long

internal fun digest(algorithm: String, value: ByteArray): ByteArray =
    MessageDigest.getInstance(algorithm).digest(value)

/** Pure-Kotlin SM3 (GB/T 32905) hash, avoiding the 8 MiB BouncyCastle runtime dependency. */
internal fun sm3(value: ByteArray): ByteArray {
    val bitLen = value.size.toLong() * 8L
    val rem = (value.size + 1) % 64
    val padZeros = if (rem <= 56) 56 - rem else 120 - rem
    val padded = ByteArray(value.size + 1 + padZeros + 8)
    value.copyInto(padded)
    padded[value.size] = 0x80.toByte()
    val lenOffset = padded.size - 8
    for (i in 0..7) padded[lenOffset + i] = (bitLen ushr ((7 - i) * 8)).toByte()

    val v = intArrayOf(
        0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600.toInt(),
        0xa96f30bc.toInt(), 0x163138aa, 0xe38dee4d.toInt(), 0xb0fb0e4e.toInt(),
    )
    val w = IntArray(68)
    val w1 = IntArray(64)
    var block = 0
    while (block < padded.size) {
        for (j in 0..15) {
            val o = block + j * 4
            w[j] = ((padded[o].toInt() and 0xff) shl 24) or
                ((padded[o + 1].toInt() and 0xff) shl 16) or
                ((padded[o + 2].toInt() and 0xff) shl 8) or
                (padded[o + 3].toInt() and 0xff)
        }
        for (j in 16..67) {
            val x = w[j - 16] xor w[j - 9] xor rol(w[j - 3], 15)
            val p1 = x xor rol(x, 15) xor rol(x, 23)
            w[j] = p1 xor rol(w[j - 13], 7) xor w[j - 6]
        }
        for (j in 0..63) w1[j] = w[j] xor w[j + 4]

        var a = v[0]; var b = v[1]; var c = v[2]; var d = v[3]
        var e = v[4]; var f = v[5]; var g = v[6]; var h = v[7]
        for (j in 0..63) {
            val t = if (j < 16) 0x79cc4519 else 0x7a879d8a
            val a12 = rol(a, 12)
            val ss1 = rol(a12 + e + rol(t, j), 7)
            val ss2 = ss1 xor a12
            val ff = if (j < 16) a xor b xor c else (a and b) or (a and c) or (b and c)
            val gg = if (j < 16) e xor f xor g else (e and f) or (e.inv() and g)
            val tt1 = ff + d + ss2 + w1[j]
            val tt2 = gg + h + ss1 + w[j]
            d = c; c = rol(b, 9); b = a; a = tt1
            h = g; g = rol(f, 19); f = e; e = tt2 xor rol(tt2, 9) xor rol(tt2, 17)
        }
        v[0] = v[0] xor a; v[1] = v[1] xor b; v[2] = v[2] xor c; v[3] = v[3] xor d
        v[4] = v[4] xor e; v[5] = v[5] xor f; v[6] = v[6] xor g; v[7] = v[7] xor h
        block += 64
    }
    return ByteArray(32).also { out ->
        for (i in 0..7) {
            val word = v[i]
            out[i * 4] = (word ushr 24).toByte()
            out[i * 4 + 1] = (word ushr 16).toByte()
            out[i * 4 + 2] = (word ushr 8).toByte()
            out[i * 4 + 3] = word.toByte()
        }
    }
}

internal fun aes(mode: String, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray =
    Cipher.getInstance("AES/$mode/NoPadding").run {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        doFinal(data)
    }

internal fun xor(a: ByteArray, b: ByteArray) =
    ByteArray(a.size) { (a[it].u() xor b[it % b.size].u()).toByte() }

internal fun rol(v: Int, n: Int) = Integer.rotateLeft(v, n)

internal fun ror(v: Int, n: Int) = Integer.rotateRight(v, n)
