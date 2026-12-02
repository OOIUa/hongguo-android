// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DanmakuEmojiTest {
    @Test fun `single code is replaced by its emoji`() {
        assertEquals("😄", DanmakuEmoji.display("[大笑]"))
        assertEquals("🤮✍️📌🙏", DanmakuEmoji.display("[吐][赶稿中][码住][求关注]"))
    }

    @Test fun `consecutive repeated codes are each replaced`() {
        assertEquals("😍😍😍", DanmakuEmoji.display("[爱慕][爱慕][爱慕]"))
    }

    @Test fun `codes found in live traffic are replaced`() {
        assertEquals("😘", DanmakuEmoji.display("[飞吻]"))
        assertEquals("🥺", DanmakuEmoji.display("[没看够]"))
        assertEquals("还没看够🥺", DanmakuEmoji.display("还没看够[没看够]"))
        assertEquals("😋", DanmakuEmoji.display("[舔屏]"))
        assertEquals("😅", DanmakuEmoji.display("[尬笑]"))
        assertEquals("💕", DanmakuEmoji.display("[送心]"))
        assertEquals("❓", DanmakuEmoji.display("[什么]"))
        assertEquals("😒", DanmakuEmoji.display("[撇嘴]"))
        assertEquals("🧐", DanmakuEmoji.display("[你细品]"))
        assertEquals("🥲", DanmakuEmoji.display("[快哭了]"))
        assertEquals("😢", DanmakuEmoji.display("[伤心]"))
        assertEquals("🔍", DanmakuEmoji.display("[探究]"))
        assertEquals("🗿", DanmakuEmoji.display("[石化]"))
        assertEquals("😨", DanmakuEmoji.display("[恐惧]"))
    }

    @Test fun `codes left over from the 2026-11-22 device log are replaced`() {
        assertEquals("🥲", DanmakuEmoji.display("[泪目]"))
        assertEquals("🥰", DanmakuEmoji.display("[暖心]"))
        assertEquals("💪", DanmakuEmoji.display("[奋斗]"))
        assertEquals("🧎", DanmakuEmoji.display("[跪了]"))
        assertEquals("🤩", DanmakuEmoji.display("[惊喜]"))
        assertEquals("🥹", DanmakuEmoji.display("[感动]"))
        assertEquals("😘", DanmakuEmoji.display("[KISS]"))
        assertEquals("好🥹", DanmakuEmoji.display("好[感动]"))
    }

    @Test fun `codes imported from the desktop port table are replaced`() {
        val codes = mapOf(
            "再见" to "👋", "拜拜" to "👋", "握手" to "🤝", "拥抱" to "🤗", "亲亲" to "😘",
            "色" to "😍", "可怜" to "🥺", "难过" to "😞", "开心" to "😄", "坏笑" to "😏",
            "调皮" to "😜", "吐舌" to "😛", "皱眉" to "😣", "翻白眼" to "🙄", "鄙视" to "😒",
            "机智" to "🤓", "灵机一动" to "💡", "捂嘴笑" to "🤭", "汗" to "😓", "睡" to "😴",
            "花" to "🌸", "强" to "💪", "吐血" to "🤮", "破涕为笑" to "😂",
        )
        for ((code, emoji) in codes) assertEquals("[$code]", emoji, DanmakuEmoji.display("[$code]"))
    }

    @Test fun `unknown code is kept verbatim`() {
        assertEquals("[不存在的表情]", DanmakuEmoji.display("[不存在的表情]"))
        assertEquals("前缀[不存在的表情]后缀", DanmakuEmoji.display("前缀[不存在的表情]后缀"))
    }

    @Test fun `plain text without brackets is returned unchanged`() {
        val text = "百万富翁了真的好看"
        assertEquals(text, DanmakuEmoji.display(text))
    }

    @Test fun `surrounding text survives replacement`() {
        assertEquals("百万富翁了😍真的😄", DanmakuEmoji.display("百万富翁了[爱慕]真的[大笑]"))
        assertEquals("门给关上呀🤦🤦🤦", DanmakuEmoji.display("门给关上呀[捂脸][捂脸][捂脸]"))
    }

    @Test fun `code lookup is case insensitive`() {
        assertEquals("🐶", DanmakuEmoji.display("[Doge]"))
        assertEquals("🐶", DanmakuEmoji.display("[doge]"))
        assertEquals("👌", DanmakuEmoji.display("[OK]"))
        assertEquals("😲", DanmakuEmoji.display("[What]"))
    }

    @Test fun `unclosed bracket is kept verbatim`() {
        assertEquals("[大笑", DanmakuEmoji.display("[大笑"))
    }

    @Test fun `image sticker placeholder is dropped`() {
        assertEquals("还是躲在水里最自在", DanmakuEmoji.display("还是躲在水里\uFFFC最自在"))
        assertEquals("", DanmakuEmoji.display("\uFFFC"))
    }

    @Test fun `sticker placeholder inside bracketed text still drops`() {
        assertEquals("好看😄", DanmakuEmoji.display("好看\uFFFC[大笑]"))
    }

    @Test fun `plain text has no emoji ranges`() {
        assertEquals(emptyList<IntRange>(), DanmakuEmoji.emojiRanges("百万富翁了真的好看"))
        assertEquals(emptyList<IntRange>(), DanmakuEmoji.emojiRanges(""))
    }

    @Test fun `emoji range covers the whole surrogate pair`() {
        assertEquals(listOf(2 until 4), DanmakuEmoji.emojiRanges("哈哈😄好看"))
        assertEquals(listOf(0 until 2, 3 until 5), DanmakuEmoji.emojiRanges("😄啊😍"))
    }

    @Test fun `zwj and variation selector clusters stay one range`() {
        // 家庭 emoji（ZWJ 连接三段）与带变体选择符的红心，都要当成一个整体跳过描边。
        val family = "👨‍👩‍👧"
        assertEquals(listOf(0 until family.length), DanmakuEmoji.emojiRanges(family))
        assertEquals(listOf(1 until 3), DanmakuEmoji.emojiRanges("好❤️"))
    }

    @Test fun `ascii digits and punctuation are not emoji`() {
        assertEquals(emptyList<IntRange>(), DanmakuEmoji.emojiRanges("666!!"))
    }

    @Test fun `cdn pack unpacks plist and icons caches on disk and resolves aliases`() {
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13)
        val plistXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0"><array><dict><key>cover_pic</key><string>cover</string><key>emoticons</key><array>
                <dict><key>desc</key><string>微笑</string><key>image</key><string>weixiao</string></dict>
                <dict><key>desc</key><string>爱慕</string><key>image</key><string>aimu</string></dict>
                <dict><key>desc</key><string>看</string><key>image</key><string>kan</string></dict>
                <dict><key>desc</key><string>玫瑰</string><key>image</key><string>meigui</string></dict>
                <dict><key>desc</key><string>bad</string><key>image</key><string>../escape</string></dict>
            </array></dict></array></plist>
        """.trimIndent()
        val archive = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                fun put(name: String, bytes: ByteArray) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(bytes)
                    zos.closeEntry()
                }
                put("emoticon.plist", plistXml.toByteArray(Charsets.UTF_8))
                put("__MACOSX/._emoticon.plist", byteArrayOf(1, 2))
                put("Emoticons.bundle/weixiao@2x.png", pngHeader)
                put("Emoticons.bundle/aimu@2x.png", pngHeader)
                put("Emoticons.bundle/kan@2x.png", pngHeader)
                put("Emoticons.bundle/meigui@2x.png", pngHeader)
            }
            out.toByteArray()
        }

        val tempRoot = Files.createTempDirectory("danmaku-emoji-pack-test").toFile()
        try {
            var fetches = 0
            var notified = 0
            val pack = DanmakuEmojiPackStore(
                rootDirProvider = { tempRoot },
                fetcher = {
                    fetches++
                    archive
                },
                clockMs = { 1_000L },
                decodeBitmap = { null },
            )
            pack.addListener { notified++ }

            assertTrue(pack.prepareSync())
            assertEquals(1, fetches)
            assertEquals(1, notified)
            assertEquals(4, pack.entryCount)
            assertEquals("weixiao", pack.imageName("微笑"))
            assertEquals("aimu", pack.imageName("爱慕"))
            assertEquals("kan", pack.imageName("狗头"))
            assertEquals("kan", pack.imageName("doge"))
            assertEquals("meigui", pack.imageName("送花"))
            assertNull(pack.imageName("bad"))
            assertArrayEquals(pngHeader, pack.pngBytes("aimu"))

            val tokens = DanmakuEmoji.tokenize("好[爱慕]\uFFFC[DOGE][没看够][未知]") { pack.imageName(it) }
            assertEquals(
                listOf(
                    DanmakuEmoji.Segment.Text("好"),
                    DanmakuEmoji.Segment.Icon("aimu", "爱慕"),
                    DanmakuEmoji.Segment.Icon("kan", "DOGE"),
                    DanmakuEmoji.Segment.Text("🥺[未知]"),
                ),
                tokens,
            )

            // Re-opening against the same cache directory loads from disk without re-fetching.
            val cached = DanmakuEmojiPackStore(
                rootDirProvider = { tempRoot },
                fetcher = {
                    fetches++
                    throw IOException("offline")
                },
                clockMs = { 2_000L },
                decodeBitmap = { null },
            )
            assertTrue(cached.prepareSync())
            assertEquals(1, fetches)
            assertEquals("weixiao", cached.imageName("微笑"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test fun `offline failure degrades cleanly to unicode fallback`() {
        val tempRoot = Files.createTempDirectory("danmaku-emoji-offline-test").toFile()
        try {
            val pack = DanmakuEmojiPackStore(
                rootDirProvider = { tempRoot },
                fetcher = { throw IOException("network unavailable") },
                clockMs = { 1_000L },
                decodeBitmap = { null },
            )
            assertFalse(pack.prepareSync())
            assertFalse(pack.isReady)
            assertNull(pack.imageName("爱慕"))
            assertEquals(
                listOf(DanmakuEmoji.Segment.Text("哈哈😍")),
                DanmakuEmoji.tokenize("哈哈[爱慕]") { pack.imageName(it) },
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}

class DanmakuPrefsTest {
    @Test fun `settings normalize every out-of-range value`() {
        val fixed = DanmakuSettings(enabled = false, coverage = 9, opacity = 66, font = 9, speed = -1).normalized()
        assertEquals(false, fixed.enabled)
        assertEquals(DanmakuPrefs.COVERAGE_LABELS.lastIndex, fixed.coverage)
        assertEquals(75, fixed.opacity)
        assertEquals(DanmakuPrefs.FONT_LABELS.lastIndex, fixed.font)
        assertEquals(0, fixed.speed)
    }

    @Test fun `labels and scales follow the selected step`() {
        assertEquals("特大", DanmakuPrefs.fontLabel(4))
        assertEquals(1.55f, DanmakuPrefs.fontScale(4))
        assertEquals("很慢", DanmakuPrefs.speedLabel(0))
        assertEquals(1.9f, DanmakuPrefs.speedScale(0))
        assertEquals("很快", DanmakuPrefs.speedLabel(4))
        assertEquals(0.42f, DanmakuPrefs.speedScale(4))
    }

    @Test fun `opacity index lines up with the stored percentage`() {
        assertEquals(0, DanmakuPrefs.opacityIndex(25))
        assertEquals(3, DanmakuPrefs.opacityIndex(100))
        assertEquals(2, DanmakuPrefs.opacityIndex(80))
    }

    @Test fun `text effects clamp to the three choices`() {
        assertEquals("白字", DanmakuPrefs.effectLabel(0))
        assertEquals("黑边", DanmakuPrefs.effectLabel(1))
        assertEquals("阴影", DanmakuPrefs.effectLabel(9))
        assertEquals(DanmakuPrefs.EFFECT_LABELS.lastIndex, DanmakuSettings(effect = 12).normalized().effect)
        assertEquals(DanmakuPrefs.EFFECT_DEFAULT, DanmakuSettings().effect)
    }

    @Test fun `coverage steps map onto screen fractions`() {
        assertEquals("1/6", DanmakuPrefs.coverageLabel(0))
        assertEquals(0.133f, DanmakuPrefs.coverageFraction(0))
        assertEquals("1/4", DanmakuPrefs.coverageLabel(1))
        assertEquals(0.2f, DanmakuPrefs.coverageFraction(1))
        assertEquals(0.2f, DanmakuPrefs.coverageFraction(DanmakuPrefs.COVERAGE_DEFAULT))
        assertEquals(0.25f, DanmakuPrefs.coverageFraction(2))
        assertEquals(0.4f, DanmakuPrefs.coverageFraction(3))
        assertEquals(1f, DanmakuPrefs.coverageFraction(4))
        // 旧存档是四档，读进来要把整组往后挪一格，1/4（旧 0）不能变成 1/5。
        assertEquals(1, DanmakuPrefs.coverageFromLegacy(0))
        assertEquals(2, DanmakuPrefs.coverageFromLegacy(1))
        assertEquals(DanmakuPrefs.COVERAGE_LABELS.lastIndex, DanmakuPrefs.coverageFromLegacy(3))
        // 新存档用千分数，任何一个值都能吸附回最近的一档。
        assertEquals(0, DanmakuPrefs.coverageFromPermille(133))
        assertEquals(1, DanmakuPrefs.coverageFromPermille(200))
        assertEquals(2, DanmakuPrefs.coverageFromPermille(250))
        assertEquals(DanmakuPrefs.COVERAGE_LABELS.lastIndex, DanmakuPrefs.coverageFromPermille(1000))
    }
}
