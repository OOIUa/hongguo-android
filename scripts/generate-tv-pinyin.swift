// SPDX-License-Identifier: GPL-3.0-only
// From the Android project on macOS:
// xcrun swift scripts/generate-tv-pinyin.swift > app/src/main/res/raw/tv_pinyin.txt
import Foundation

// GB18030 preserves the GB2312 level-one block, B0A1 through D7F9 (94 positions per row).
var bytes = [UInt8]()
for i in 0..<3755 {
    bytes.append(0xb0 + UInt8(i / 94))
    bytes.append(0xa1 + UInt8(i % 94))
}
let encoding = CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)
let common = String(bytes: bytes, encoding: String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(encoding)))!
precondition(Set(common).count == 3755)

// Rank frequent title words and names first, including some characters outside level one.
let preferred = """
红果短剧 重生 女王 霸总 逆袭 闪婚 萌宝 总裁 甜宠 赘婿 战神 穿越 爱情 千金 离婚 复仇 王妃
我你他她的了是在不有这人来回家后上天与下去一二三十万年日月时们大好小新真从就为只要还
夫人 老公 少爷 娇妻 爸妈 儿子 爹地 妈咪 哥姐 弟妹 首富 豪门 神医 都市 觉醒 系统 无敌
长安 安宁 归来 将军 皇帝 太子 公主 陛下 天下 风云 龙凤 修仙 九霄 山海 江湖 替嫁 再见
林苏沈陆顾傅秦霍厉裴宋白陈李张周王谢许赵刘杨慕容叶萧楚姜江唐贺南宫 偏执 腹黑 心动
妍娜馨熙宸璇玥瑶昕岚宇沐晨辰煜昊琛婉瑜甄懿墨兮卿衍靳渊翊晏初阮乔汐莞骁霆珩屿泽
"""
let readings: [Character: String] = [
    "重": "zhong chong", "长": "chang zhang", "乐": "le yue", "行": "xing hang",
    "还": "hai huan", "传": "chuan zhuan", "都": "dou du", "朝": "chao zhao",
    "单": "dan shan chan", "曾": "zeng ceng", "仇": "chou qiu", "解": "jie xie",
    "薄": "bo bao", "角": "jiao jue", "藏": "cang zang", "地": "di de",
    "了": "le liao", "着": "zhe zhao zhuo", "得": "de dei", "血": "xue xie",
    "恶": "e wu", "便": "bian pian", "奇": "qi ji", "落": "luo la lao",
]
var seen = Set<Character>()
var candidates = [String: String]()
for character in preferred + common where !character.isWhitespace && seen.insert(character).inserted {
    let pinyin = readings[character] ?? String(character).applyingTransform(.mandarinToLatin, reverse: false)!
        .lowercased().decomposedStringWithCanonicalMapping
        .replacingOccurrences(of: "u\u{0308}", with: "v", options: .literal)
        .folding(options: .diacriticInsensitive, locale: nil)
    for key in pinyin.split(separator: " ") {
        precondition(key.utf8.allSatisfy { (97...122).contains($0) }, "Unexpected spelling for \(character)")
        candidates[String(key), default: ""].append(character)
    }
}
for key in candidates.keys.sorted() { print(key, candidates[key]!) }
