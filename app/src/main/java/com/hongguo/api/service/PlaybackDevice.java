// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service;

import com.hongguo.api.util.Crypto;
import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.util.Http;
import com.hongguo.api.util.Json;
import com.hongguo.api.util.Log;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.math.BigInteger;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/**
 * 匿名播放设备注册：播放接口 multi_video_model/v1 自 2026-10-27 起校验设备身份。
 *
 * <p>此前每次请求随机生成一对互不关联的 iid/device_id，上游返回 HTTP 200 + 0 字节
 * （软拦截）；同一请求改用平台 device_register 注册得到的匿名身份、且不带签名头后，
 * 正常返回 code=0 与完整片源。
 *
 * <p>同步来源（均为 2026-10-27）：
 * <ul>
 *   <li>tsukiyo-zero/hongguoTV {@code 3889318}（DeviceRegister.kt / PlaybackDeviceSession.kt，GPL-3.0-only）</li>
 *   <li>jackotom/hongguo-drama 3.9 {@code 5febca2}（playback-device.js，GPL-3.0-only）</li>
 *   <li>sunnysky123/hongguo-web 1.1.5 {@code 79babdf}（playback-device.js）</li>
 * </ul>
 *
 * <p>ttEncrypt 请求体：{@code 746305100000(6B) || random(32B) ||
 * AES-128-CBC(SHA512(gzip) || gzip)}，key/iv = SHA512(SHA512(random) || KDF_SALT) 前 32 字节。
 *
 * <p>本地取舍：
 * <ul>
 *   <li>播放和推荐分别保存注册身份，与账号模块的注册设备独立。凭据仅存应用私有目录。</li>
 *   <li>上游三个实现对失败的处理不同（两个 JS 实现缓存失败直到重启，Kotlin 实现每次重试）。
 *       Android 进程可能在离线时首次播放、随后长期驻留，因此这里只在 {@link #FAILURE_COOLDOWN_MS}
 *       内复用失败结果：既避免预加载与重试造成注册风暴，又不需要用户杀进程才能恢复。</li>
 * </ul>
 */
public final class PlaybackDevice {

    private PlaybackDevice() {}

    static final String REGISTER_URL =
            "https://log5-applog-lf.fqnovel.com/service/2/device_register/"
            + "?tt_data=a&cronet_version=8d40f833_2026-03-03"
            + "&ttnet_version=4.2.243.31-douyin&use_store_region_cookie=1";

    /** 注册请求固定主机（自检与排障用）。 */
    public static final String REGISTER_HOST = "log5-applog-lf.fqnovel.com";

    /** 匿名设备激活（{@code app_alert_check}，官方客户端注册后必走一次）。 */
    static final String ACTIVATE_URL =
            "https://log5-applog-lf.fqnovel.com/service/2/app_alert_check/";

    /** ttEncrypt 固定盐；与 AppSource 解密媒体 URL 的常量段相同。 */
    private static final byte[] KDF_SALT = Crypto.unhex(
            "4dd4c2e6b83162090e52b3c7a6733ba41cb2462b829ab58a196b39db57177524"
            + "f49baf7f08e8d68d26a72e37c1a95a2f1f05a51892aef2949732b62a38aadd58");

    private static final byte[] MAGIC = Crypto.unhex("746305100000");

    /** 注册失败后在此时长内直接复用失败结果。 */
    static final long FAILURE_COOLDOWN_MS = 10_000L;

    private static final int TIMEOUT_MS = 8_000;
    /** 激活是尽力而为的旁路请求，超时要比注册短，避免拖慢起播。 */
    private static final int ACTIVATE_TIMEOUT_MS = 3_000;

    private static final Set<String> ALLOWED_COOKIES =
            new java.util.HashSet<>(Arrays.asList("install_id", "ttreq", "store-region", "store-region-src"));

    private static final Pattern VALID_ID = Pattern.compile("[0-9]{1,30}");

    private static final SecureRandom RND = new SecureRandom();

    /** 注册得到的匿名播放身份。toString 不输出真实值。 */
    public static final class Identity {
        public final String deviceId;
        public final String iid;
        public final String cdid;
        /** 注册响应下发的匿名 Cookie；可能为空。 */
        public final String cookie;
        /** 注册下发的不透明设备标识（klink_egdi），官方播放 query 会带；可能为空。 */
        public final String egdi;
        public final AndroidPlaybackProfile.Hardware hardware;

        public Identity(String deviceId, String iid, String cdid, String cookie) {
            this(deviceId, iid, cdid, cookie, "");
        }

        public Identity(String deviceId, String iid, String cdid, String cookie, String egdi) {
            this(deviceId, iid, cdid, cookie, egdi, AndroidPlaybackProfile.DEFAULT_HARDWARE);
        }

        public Identity(String deviceId, String iid, String cdid, String cookie, String egdi,
                AndroidPlaybackProfile.Hardware hardware) {
            this.deviceId = deviceId;
            this.iid = iid;
            this.cdid = cdid;
            this.cookie = cookie;
            this.egdi = egdi == null ? "" : egdi;
            this.hardware = hardware == null ? AndroidPlaybackProfile.DEFAULT_HARDWARE : hardware;
        }

        /** A renewal can update credentials without changing the device bound to a recommendation cursor. */
        public boolean sameDevice(Identity other) {
            return other != null && deviceId.equals(other.deviceId) && iid.equals(other.iid)
                    && cdid.equals(other.cdid);
        }

        @Override
        public String toString() {
            return "PlaybackDevice.Identity([redacted])";
        }
    }

    /** 注册失败；消息可直接展示给用户。 */
    public static final class RegistrationException extends IOException {
        private final long retryAt;

        private RegistrationException(String message) { this(message, null, 0); }

        private RegistrationException(String message, Throwable cause, long retryAt) {
            super(message, cause);
            this.retryAt = retryAt;
        }

        private RegistrationException forPlayback() {
            if (getCause() instanceof AppSource.PlaybackRejectedException)
                throw (AppSource.PlaybackRejectedException) getCause();
            return this;
        }
    }

    /** 注册响应（状态码 + 正文）。 */
    static final class Reply {
        final int status;
        final String text;
        final List<String> setCookies;
        final String retryAfter;

        Reply(int status, String text) {
            this(status, text, Collections.emptyList());
        }

        Reply(int status, String text, List<String> setCookies) {
            this(status, text, setCookies, null);
        }

        Reply(int status, String text, List<String> setCookies, String retryAfter) {
            this.status = status;
            this.text = text;
            this.setCookies = setCookies;
            this.retryAfter = retryAfter == null ? "" : retryAfter.trim();
        }
    }

    /** 可替换的注册传输（JVM 测试注入）；生产实现见 {@link #httpRegister}。 */
    interface Transport {
        Reply post(String url, Map<String, String> headers, byte[] body) throws IOException;

        /**
         * 设备激活用的无正文 GET（{@code app_alert_check}）。
         * 测试注入的传输默认不实现，返回 null 即跳过激活，不影响既有用例。
         */
        default Reply get(String url, Map<String, String> headers) throws IOException {
            return null;
        }
    }

    private static final Transport HTTP_TRANSPORT = new Transport() {
        @Override
        public Reply post(String url, Map<String, String> headers, byte[] body) throws IOException {
            return httpRegister(url, headers, body);
        }

        @Override
        public Reply get(String url, Map<String, String> headers) throws IOException {
            return httpGet(url, headers);
        }
    };
    private static Transport transport = HTTP_TRANSPORT;
    private static RegistrationException lastFailure;
    private static long retryAt;
    private static long clockOffsetForTest;

    // ==================== 入口 ====================

    /**
     * 注册一个新的匿名播放身份。身份可能只能用一次（同步自 hongguo-drama 5.5），所以每次取播放信息都
     * 重新注册，并发调用各注册各的，注册期间不持锁。失败在冷却期内直接复用，避免预加载与重试造成注册风暴。
     */
    public static Identity fresh() throws IOException {
        return freshWithHardware(AndroidPlaybackProfile.DEFAULT_HARDWARE);
    }

    static Identity freshWithHardware(AndroidPlaybackProfile.Hardware hardware) throws IOException {
        return registerDevice(hardware, null);
    }

    private static Identity registerDevice(AndroidPlaybackProfile.Hardware hardware, Identity existing) throws IOException {
        checkCancellation();
        long now;
        synchronized (PlaybackDevice.class) {
            now = now();
            if (lastFailure != null && now < retryAt) throw lastFailure.forPlayback();
            lastFailure = null;
        }
        try {
            Identity identity = register(now, hardware, existing);
            checkCancellation();
            return identity;
        } catch (Exception e) {
            checkCancellation();
            if (e instanceof java.util.concurrent.CancellationException) throw (java.util.concurrent.CancellationException) e;
            if (e instanceof InterruptedIOException && !(e instanceof SocketTimeoutException))
                throw (InterruptedIOException) e;
            RegistrationException failure = e instanceof RegistrationException ? (RegistrationException) e
                    : new RegistrationException("匿名播放设备注册失败，请检查网络后重试。", e, 0);
            recordFailure(failure);
            throw failure.forPlayback();
        }
    }

    private static void checkCancellation() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("播放请求已取消");
    }

    private static volatile RecommendationDevice recommendationDevice =
            newRecommendationDevice(null, AndroidPlaybackProfile.DEFAULT_HARDWARE);

    private static RecommendationDevice newRecommendationDevice(File directory,
            AndroidPlaybackProfile.Hardware hardware) {
        AndroidPlaybackProfile.Hardware targetHardware =
                hardware == null ? AndroidPlaybackProfile.DEFAULT_HARDWARE : hardware;
        ScheduledThreadPoolExecutor worker = directory == null ? null : new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "RecommendationDevice");
            thread.setDaemon(true);
            return thread;
        });
        if (worker != null) worker.setRemoveOnCancelPolicy(true);
        return new RecommendationDevice(directory, targetHardware, PlaybackDevice::now,
                previous -> registerDevice(
                        previous != null && previous.hardware != null ? previous.hardware : targetHardware,
                        previous), worker);
    }

    public static void initializeRecommendationIdentityStorage(File directory) {
        initializeRecommendationIdentityStorage(directory, AndroidPlaybackProfile.DEFAULT_HARDWARE);
    }

    public static void initializeRecommendationIdentityStorage(File directory,
            AndroidPlaybackProfile.Hardware hardware) {
        recommendationDevice = newRecommendationDevice(directory, hardware);
    }

    public static void setRecommendationForeground(boolean foreground) {
        recommendationDevice.setForeground(foreground);
    }

    public static Identity recommendation() throws InterruptedIOException {
        return recommendationDevice.get();
    }

    public static void forgetRecommendation(Identity identity) {
        recommendationDevice.forget(identity);
    }

    private static synchronized void recordFailure(RegistrationException failure) {
        long now = now();
        long until = Math.max(now + FAILURE_COOLDOWN_MS, failure.retryAt);
        // Concurrent failures must not clear a refusal or shorten the server's delay.
        if (lastFailure != null && retryAt > now && lastFailure.getCause() instanceof AppSource.PlaybackRejectedException
                && (!(failure.getCause() instanceof AppSource.PlaybackRejectedException) || until <= retryAt)) return;
        lastFailure = failure;
        retryAt = until;
    }

    private static long retryDate(String value) {
        try {
            if (value.matches("[0-9]{1,10}")) return now() + Long.parseLong(value) * 1_000L;
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
        } catch (java.time.DateTimeException | ArithmeticException ignored) {
            return 0;
        }
    }

    private static Identity register(long now, AndroidPlaybackProfile.Hardware hardware, Identity existing) throws Exception {
        String cdid = existing == null ? UUID.randomUUID().toString() : existing.cdid;
        byte[] random = new byte[32];
        RND.nextBytes(random);
        byte[] body = buildBody(now, cdid, random, hardware, existing);
        Reply res = transport.post(REGISTER_URL, headers(body, now, hardware), body);
        checkCancellation();
        boolean refused = res.status == 401 || res.status == 403;
        if (refused || res.status == 429 || !res.retryAfter.isEmpty()) {
            String reason = refused ? "请求被拒绝" : res.status == 429 ? "请求过于频繁" : "服务要求稍后重试";
            String message = "匿名设备注册" + reason + "（HTTP " + res.status + "）";
            throw new RegistrationException(message, new AppSource.PlaybackRejectedException(message, !refused),
                    res.retryAfter.isEmpty() ? 0 : retryDate(res.retryAfter));
        }
        if (res.status != 200)
            throw new RegistrationException("匿名设备注册服务暂时不可用（HTTP " + res.status + "），请稍后重试。");
        if (res.text == null || res.text.isEmpty()) throw new RegistrationException("匿名设备注册服务返回空响应，请稍后重试。");
        Map<String, Object> j;
        try {
            j = Json.parseObject(res.text);
        } catch (Exception e) {
            throw new RegistrationException("匿名设备注册响应格式无效，请稍后重试。");
        }
        Identity identity = parse(j, cdid, cookieHeader(res.setCookies), hardware);
        if (identity.cookie.isEmpty() && identity.sameDevice(existing)) {
            identity = new Identity(identity.deviceId, identity.iid, cdid,
                    existing.cookie, identity.egdi, hardware);
        }
        activate(identity);
        return identity;
    }

    /**
     * 注册后立刻做一次 {@code app_alert_check} 激活（官方客户端流程，2026-11-24 对齐 lvguo-tv）。
     *
     * 未激活的匿名设备在播放接口上会被当成低质量设备，返回 HTTP 200 + 0 字节。
     * 激活失败不阻断取流：只记一行诊断，签名照常进行。
     */
    static void activate(Identity identity) {
        if (identity == null || identity.deviceId.isEmpty() || identity.iid.isEmpty()) return;
        try {
            String url = ACTIVATE_URL
                    + "?aid=8662&app_name=novelread&channel=" + AndroidPlaybackProfile.CHANNEL
                    + "&device_id=" + identity.deviceId
                    + "&iid=" + identity.iid
                    + "&device_platform=android&os=android"
                    + "&version_code=" + AndroidPlaybackProfile.VERSION_CODE
                    + "&version_name=" + AndroidPlaybackProfile.VERSION_NAME
                    + "&_rticket=" + now();
            Map<String, String> h = new java.util.LinkedHashMap<>();
            h.put("User-Agent", identity.hardware.userAgent());
            h.put("Accept", "application/json");
            Reply res = transport.get(url, h);
            Log.info("app_alert_check -> " + (res == null ? "skipped" : res.status));
        } catch (Exception e) {
            Log.info("app_alert_check -> failed " + e.getClass().getSimpleName());
        }
    }

    /** 只留匿名注册下发的四个 Cookie，其他一律丢弃。 */
    static String cookieHeader(List<String> setCookies) {
        Map<String, String> kept = new java.util.LinkedHashMap<>();
        for (String line : setCookies) {
            String pair = line == null ? "" : line.split(";", 2)[0].trim();
            int eq = pair.indexOf('=');
            if (eq <= 0 || eq == pair.length() - 1) continue;
            String name = pair.substring(0, eq);
            if (ALLOWED_COOKIES.contains(name)) kept.put(name, pair.substring(eq + 1));
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : kept.entrySet()) {
            if (out.length() > 0) out.append("; ");
            out.append(e.getKey()).append('=').append(e.getValue());
        }
        return out.toString();
    }

    // ==================== 请求构造 ====================

    static Map<String, String> headers(byte[] body, long now) throws Exception {
        return headers(body, now, AndroidPlaybackProfile.DEFAULT_HARDWARE);
    }

    private static Map<String, String> headers(byte[] body, long now, AndroidPlaybackProfile.Hardware hardware) throws Exception {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        h.put("User-Agent", hardware.userAgent());
        h.put("Accept", "application/json");
        h.put("Content-Type", "application/octet-stream;tt-data=a");
        h.put("log-encode-type", "gzip");
        h.put("x-ss-dp", "8662");
        h.put("x-ss-req-ticket", String.valueOf(now));
        h.put("x-vc-bdturing-sdk-version", "4.0.3.cn");
        h.put("lc", "101");
        h.put("sdk-version", "2");
        h.put("passport-sdk-version", "5051452");
        h.put("x-neptune", "-8|50:51:59:30:40:47:49:39");
        h.put("x-ss-stub", Crypto.md5HexUpper(body));
        return h;
    }

    /** 注册 JSON 使用机型标签，不含账号或设备序列号。 */
    static Map<String, Object> payload(long now, String cdid) {
        return payload(now, cdid, AndroidPlaybackProfile.DEFAULT_HARDWARE, null);
    }

    private static Map<String, Object> payload(long now, String cdid, AndroidPlaybackProfile.Hardware hardware,
            Identity existing) {
        Map<String, Object> header = Json.obj();
        if (existing != null) {
            header.put("device_id", existing.deviceId);
            header.put("install_id", existing.iid);
        }
        header.put("display_name", "红果免费短剧");
        header.put("update_version_code", Integer.parseInt(AndroidPlaybackProfile.VERSION_CODE));
        header.put("manifest_version_code", Integer.parseInt(AndroidPlaybackProfile.VERSION_CODE));
        header.put("app_version_minor", AndroidPlaybackProfile.VERSION_NAME);
        header.put("aid", 8662);
        header.put("channel", AndroidPlaybackProfile.CHANNEL);
        header.put("package", "com.phoenix.read");
        header.put("app_version", AndroidPlaybackProfile.VERSION_NAME);
        header.put("version_code", Integer.parseInt(AndroidPlaybackProfile.VERSION_CODE));
        header.put("sdk_version", "3.7.0-rc.34-fanqie-xiaoshuo");
        header.put("sdk_target_version", 29);
        header.put("git_hash", "3a88f4e");
        header.put("os", "Android");
        header.put("os_version", AndroidPlaybackProfile.OS_VERSION);
        header.put("os_api", AndroidPlaybackProfile.OS_API);
        header.put("device_model", hardware.model);
        header.put("device_brand", hardware.brand);
        header.put("device_manufacturer", hardware.manufacturer);
        header.put("cpu_abi", "arm64-v8a");
        header.put("release_build", "b5e187f");
        header.put("density_dpi", AndroidPlaybackProfile.DPI);
        header.put("display_density", "mdpi");
        header.put("resolution", AndroidPlaybackProfile.query().get("resolution").replace("*", "x"));
        header.put("language", "zh");
        header.put("timezone", 8);
        header.put("access", "wifi");
        header.put("not_request_sender", 0);
        header.put("carrier", "CHINA MOBILE");
        header.put("mcc_mnc", "46000");
        header.put("rom", AndroidPlaybackProfile.BUILD);
        header.put("rom_version", AndroidPlaybackProfile.ROM_VERSION);
        header.put("cdid", cdid);
        header.put("sig_hash", "56a962410c494bbaf0b58dba20cae56f");
        byte[] openudid = new byte[8];
        RND.nextBytes(openudid);
        header.put("openudid", Crypto.hex(openudid));
        header.put("clientudid", UUID.randomUUID().toString());
        header.put("ipv6_list", Json.arr());
        header.put("region", "CN");
        header.put("tz_name", "Asia/Shanghai");
        header.put("tz_offset", 28800);
        header.put("sim_region", "cn");
        header.put("sim_serial_number", Json.arr());
        header.put("oaid_may_support", false);
        header.put("req_id", UUID.randomUUID().toString());
        header.put("device_platform", "android");
        Map<String, Object> custom = Json.obj();
        custom.put("account_region_src", "fallback");
        custom.put("account_region", "cn");
        custom.put("host_bit", 64);
        custom.put("dragon_device_type", "phone");
        header.put("custom", custom);
        header.put("pre_installed_channel", "");
        header.put("apk_first_install_time", now);
        header.put("is_system_app", 0);
        header.put("sdk_flavor", "china");
        header.put("guest_mode", 0);

        Map<String, Object> out = Json.obj();
        out.put("magic_tag", "ss_app_log");
        out.put("header", header);
        out.put("_gen_time", now);
        return out;
    }

    /** ttEncrypt(gzip(payload))。random 由调用方提供，便于测试解密往返。 */
    static byte[] buildBody(long now, String cdid, byte[] random) throws Exception {
        return buildBody(now, cdid, random, AndroidPlaybackProfile.DEFAULT_HARDWARE, null);
    }

    private static byte[] buildBody(long now, String cdid, byte[] random, AndroidPlaybackProfile.Hardware hardware,
            Identity existing) throws Exception {
        if (random.length != 32) throw new IllegalArgumentException("random must be 32 bytes");
        byte[] json = Json.stringify(payload(now, cdid, hardware, existing)).getBytes(StandardCharsets.UTF_8);
        byte[] compressed = gzip(json);
        byte[] derived = deriveKeyIv(random);
        byte[] plaintext = concat(MessageDigest.getInstance("SHA-512").digest(compressed), compressed);
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(derived, 0, 16, "AES"),
                new IvParameterSpec(derived, 16, 16));
        return concat(MAGIC, random, c.doFinal(plaintext));
    }

    static byte[] deriveKeyIv(byte[] random) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        byte[] inner = sha.digest(random);
        sha.update(inner);
        sha.update(KDF_SALT);
        return Arrays.copyOf(sha.digest(), 32);
    }

    // ==================== 响应解析 ====================

    static Identity parse(Map<String, Object> j, String cdid, String cookie) throws IOException {
        return parse(j, cdid, cookie, AndroidPlaybackProfile.DEFAULT_HARDWARE);
    }

    private static Identity parse(Map<String, Object> j, String cdid, String cookie, AndroidPlaybackProfile.Hardware hardware)
            throws IOException {
        if (j == null) throw new RegistrationException("匿名设备注册响应格式无效，请稍后重试。");
        try {
            AppSource.checkPlaybackBusinessRejection(j);
        } catch (AppSource.PlaybackRejectedException rejected) {
            String message = "匿名设备注册失败，" + rejected.getMessage();
            throw new RegistrationException(message, new AppSource.PlaybackRejectedException(message), 0);
        }
        Object code = j.containsKey("code") ? j.get("code") : j.get("Code");
        if (code != null && !"0".equals(code.toString())) throw new RegistrationException("匿名设备注册未成功，请稍后重试。");
        String deviceId = responseId(j, "device_id");
        String iid = responseId(j, "install_id");
        if (deviceId.isEmpty() || iid.isEmpty()) throw new RegistrationException("匿名设备注册服务未返回有效设备信息，请稍后重试。");
        return new Identity(deviceId, iid, cdid, cookie, responseEgdi(j), hardware);
    }

    /** 注册响应里的 {@code klink_egdi}（不透明字符串，可能直接给也可能包一层 data）。 */
    static String responseEgdi(Map<String, Object> j) {
        Object v = j.get("klink_egdi");
        if (v == null || "".equals(v)) {
            Object data = j.get("data");
            if (data instanceof Map) v = ((Map<?, ?>) data).get("klink_egdi");
        }
        return v instanceof String ? ((String) v).trim() : "";
    }

    /**
     * 优先取 {@code <name>_str}，否则取数值字段。19 位 ID 必须保持精确：
     * 只接受十进制字符串、Long 或 BigInteger 形式的正整数，拒绝浮点（可能已丢精度）和零。
     */
    static String responseId(Map<String, Object> j, String name) {
        Object preferred = j.get(name + "_str");
        Object v = (preferred == null || "".equals(preferred)) ? j.get(name) : preferred;
        String s;
        if (v instanceof String) {
            s = ((String) v).trim();
        } else if (v instanceof Long || v instanceof Integer || v instanceof BigInteger) {
            s = v.toString();
        } else {
            return "";
        }
        if (!VALID_ID.matcher(s).matches()) return "";
        return new BigInteger(s).signum() > 0 ? s : "";
    }

    // ==================== 传输与工具 ====================

    private static Reply httpRegister(String url, Map<String, String> headers, byte[] body)
            throws IOException {
        Http.Req req = new Http.Req(url).method("POST").timeout(TIMEOUT_MS);
        req.followRedirect = false;
        for (Map.Entry<String, String> e : headers.entrySet()) req.header(e.getKey(), e.getValue());
        req.body(body);
        Http.Resp res = Http.send(req);
        List<String> setCookies = new java.util.ArrayList<>();
        for (Map.Entry<String, List<String>> e : res.headers.entrySet()) {
            if ("Set-Cookie".equalsIgnoreCase(e.getKey())) setCookies.addAll(e.getValue());
        }
        return new Reply(res.status, res.text(), setCookies, res.header("Retry-After"));
    }

    private static Reply httpGet(String url, Map<String, String> headers) throws IOException {
        Http.Req req = new Http.Req(url).method("GET").timeout(ACTIVATE_TIMEOUT_MS);
        req.followRedirect = false;
        for (Map.Entry<String, String> e : headers.entrySet()) req.header(e.getKey(), e.getValue());
        Http.Resp res = Http.send(req);
        return new Reply(res.status, res.text(), Collections.emptyList());
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length / 2 + 64);
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(data);
        }
        return bos.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int off = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, off, p.length);
            off += p.length;
        }
        return out;
    }

    private static long now() {
        return System.currentTimeMillis() + clockOffsetForTest;
    }

    // ==================== 测试钩子（包内可见） ====================

    static synchronized void resetForTest(Transport t) {
        transport = t == null ? HTTP_TRANSPORT : t;
        lastFailure = null;
        retryAt = 0;
        clockOffsetForTest = 0;
        recommendationDevice = newRecommendationDevice(null, AndroidPlaybackProfile.DEFAULT_HARDWARE);
    }

    static synchronized void advanceClockForTest(long ms) {
        clockOffsetForTest += ms;
    }
}
