package com.hongguo.api.service;

/**
 * 官网访客播放仍需读取页面中的嵌套 JSON。
 *
 * 移植参考：jackotom/hongguo-drama src/native/hongguo.js（GPL-3.0）。
 */
public final class WebSource {

    private WebSource() {}

    static final String SITE_ORIGIN = "https://hongguoduanju.com";

    /** 从 openIdx 处的开括号做起平衡扫描，返回匹配闭括号下标（尊重字符串与转义）。 */
    static int matchBracket(String s, int openIdx, char open, char close) {
        int depth = 0;
        boolean inStr = false;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\\') { i++; continue; }
                if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') { inStr = true; continue; }
            if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }
}
