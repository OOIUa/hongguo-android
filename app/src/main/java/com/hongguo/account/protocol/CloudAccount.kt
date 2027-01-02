// SPDX-License-Identifier: GPL-3.0-only
// Adapted from tsukiyo-zero/hongguoTV at 34c793055fa897075d9061dc7d62ee84031ef855.
// SPDX-License-Identifier: GPL-3.0-only
// Account endpoint shapes referenced from charlie901208/HGTV feat/phone-login, 2026-10-21.
package com.hongguo.account.protocol

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException

enum class AccountCredentialSource { WEBSITE, APP }

data class AccountCredentials(val cookie: String, val deviceId: String = "", val installId: String = "",
    val device: Map<String,String> = emptyMap(), val appDeviceCookie: String = "",
    val source: AccountCredentialSource = AccountCredentialSource.WEBSITE) {
    fun toJson() = JSONObject().put("cookie",cookie).put("deviceId",deviceId).put("installId",installId)
        .put("device",JSONObject(device)).put("appDeviceCookie", normalizeAppDeviceCookie(appDeviceCookie))
        .put("source", source.name).toString()
    override fun toString() = "AccountCredentials([redacted])"
    companion object {
        fun fromJson(value: String): AccountCredentials {
            require(value.length <= 131072) { "账号凭据过大" }
            val json=parseObject(value); val device=json.optJSONObject("device") ?: JSONObject()
            return AccountCredentials(json.str("cookie"),json.str("deviceId"),json.str("installId"),
                device.keys().asSequence().associateWith { device.str(it) }, normalizeAppDeviceCookie(json.str("appDeviceCookie")),
                AccountCredentialSource.entries.firstOrNull { it.name == json.str("source") } ?: AccountCredentialSource.WEBSITE)
                .also { checkCookie(it.cookie) }
        }
    }
}

private val APP_DEVICE_COOKIE_NAMES = listOf("install_id", "ttreq", "store-region", "store-region-src")

/** Website cookies and app registration cookies have independent owners and persistence fields. */
internal fun normalizeAppDeviceCookie(value: String): String {
    require(value.length <= 16384 && value.none { it.code < 32 || it.code == 127 }) { "账号设备凭据格式无效" }
    val pairs = linkedMapOf<String, String>()
    value.split(';').forEach { part ->
        val name = part.substringBefore('=').trim()
        val token = part.substringAfter('=', "").trim()
        if (name in APP_DEVICE_COOKIE_NAMES && token.isNotEmpty()) pairs[name] = token
    }
    return APP_DEVICE_COOKIE_NAMES.mapNotNull { name -> pairs[name]?.let { "$name=$it" } }.joinToString("; ")
}

/** Flatten only root-path cookies that can be reused across every app account endpoint. */
internal fun registeredAppDeviceCookies(registrationUrl: HttpUrl, apiUrl: HttpUrl, headers: Headers): String {
    val target = apiUrl.resolve("/reading/user/info/v1/") ?: return ""
    return normalizeAppDeviceCookie(Cookie.parseAll(registrationUrl, headers).filter {
        it.name in APP_DEVICE_COOKIE_NAMES && it.path == "/" && it.matches(target) && it.expiresAt > System.currentTimeMillis()
    }.joinToString("; ") { "${it.name}=${it.value}" })
}

/** Keep the original session; registered device values replace stale names on app requests only. */
internal fun appRequestCookie(credentials: AccountCredentials): String {
    checkCookie(credentials.cookie)
    val pairs = linkedMapOf<String, String>()
    credentials.cookie.split(';').forEach { part ->
        val name = part.substringBefore('=').trim()
        val token = part.substringAfter('=', "").trim()
        if (name.isNotEmpty() && token.isNotEmpty()) pairs.putIfAbsent(name, token)
    }
    normalizeAppDeviceCookie(credentials.appDeviceCookie).split(';').forEach { part ->
        val name = part.substringBefore('=').trim()
        if (name in APP_DEVICE_COOKIE_NAMES) pairs[name] = part.substringAfter('=', "").trim()
    }
    // Old encrypted snapshots did not keep registration cookies. Their stable iid is authoritative.
    if (validIdentifier(credentials.installId)) pairs["install_id"] = credentials.installId
    return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
internal object AccountCredentialsParser {
    fun parseHeader(value: String) = AccountCredentials(value)
}
data class CloudProfile(val id: String,val nickname: String,val avatarUrl: String = "")
data class CloudProgress(val series: Series,val episodeId: String,val episodeIndex: Int,val position: Long,val duration: Long,val updatedAt: Long,val episodeCount: Int=0)

data class CloudFavorite(val series: Series, val collectedAt: Long, val bookType: Int? = null)

/** Membership must be checked on the full response, before the 200-card display limit. */
class FavoriteShelf internal constructor(
    private val rows: List<CloudFavorite>,
    private val incomplete: Boolean = false,
    private val ambiguous: Set<String> = emptySet(),
) : AbstractList<CloudFavorite>() {
    override val size get() = rows.size
    override fun get(index: Int) = rows[index]
    val complete get() = !incomplete && ambiguous.isEmpty()

    internal fun checkedItem(id: String): CloudFavorite? {
        val item = rows.firstOrNull { it.series.id == id }
        if (id in ambiguous || (!complete && item == null)) throw IOException("无法核对该作品的收藏状态")
        return item
    }

    internal fun withDetails(fill: (Series) -> Series) =
        FavoriteShelf(rows.map { it.copy(series = fill(it.series)) }, incomplete, ambiguous)
}

data class CloudLike(val series: Series,val likedAt: Long)

/** Counters of the signed-in account; null when the platform does not report one. */
data class CloudStats(val follows: Int? = null, val fans: Int? = null, val likes: Int? = null, val signature: String = "")

data class CloudReservation(
    val series: Series,
    val online: Boolean,
    val publishAt: Long,
    val publishText: String = "",
    /** Deletion uses the reservation item key, which can differ from the playback series ID. */
    val itemId: String = "",
    val itemType: Int? = null,
)

class CloudAccountClient internal constructor(
    http: OkHttpClient,
    private val apiBase: HttpUrl,
    private val registrationUrl: HttpUrl,
    private val websiteBase: HttpUrl = apiBase,
    hardware: com.hongguo.api.playback.AndroidPlaybackProfile.Hardware? =
        com.hongguo.api.playback.AndroidPlaybackProfile.localHardware(),
    private val followingListBase: HttpUrl = apiBase,
    private val followingActionBase: HttpUrl = apiBase,
) {
    constructor(http: OkHttpClient) : this(http, "https://api5-normal-sinfonlinea.fqnovel.com".toHttpUrl(),
        DeviceRegister.url().toHttpUrl(), WebLogin.BASE.toHttpUrl(),
        followingListBase = "https://api5-normal-sinfonlineb.fqnovel.com".toHttpUrl(),
        followingActionBase = "https://api5-normal-lq.fqnovel.com".toHttpUrl())
    private val transport = ProtocolTransport(http)
    private val registrationDevice = VendorConstants.registrationDevice(hardware).apply {
        put("cdid", java.util.UUID.randomUUID().toString())
        put("openudid", java.util.UUID.randomUUID().toString().replace("-", "").take(16))
        put("clientudid", java.util.UUID.randomUUID().toString())
        put("apk_first_install_time", System.currentTimeMillis().toString())
    }.toMap()
    fun cancelAll() = transport.cancelAll()

    /** Reuse a persisted registered identity; never rotate an authenticated account's device. */
    fun prepareCredentials(web: AccountCredentials): AccountCredentials = verifyAccountStage(AccountVerificationStage.DEVICE) {
        checkCookie(web.cookie)
        if (validIdentifier(web.deviceId) && validIdentifier(web.installId)) return@verifyAccountStage web
        val registered = registerDevice() ?: throw AccountProtocolException("账号设备初始化失败，请稍后重试")
        web.copy(deviceId = registered.deviceId, installId = registered.installId, device = registered.device,
            appDeviceCookie = normalizeAppDeviceCookie(registered.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }))
    }
    fun registerDevice(): DeviceRegister.Registered? {
        val body=DeviceRegister.payload(registrationDevice)
        val request=Request.Builder().url(registrationUrl)
        DeviceRegister.headers(body,registrationDevice).forEach { (k,v) -> request.header(k,v) }
        request.post(body.toRequestBody("application/octet-stream".toMediaType()).oneShot())
        return transport.execute(request.build()) {
            val appCookies = registeredAppDeviceCookies(registrationUrl, apiBase, it.headers)
            val cookieMap = appCookies.split(';').mapNotNull { part ->
                val name = part.substringBefore('=').trim()
                if (name in APP_DEVICE_COOKIE_NAMES) name to part.substringAfter('=', "").trim() else null
            }.toMap()
            DeviceRegister.parse(cloudResponse(it), emptyList())?.copy(device = registrationDevice, cookies = cookieMap)
        }
    }
    private fun json(credentials: AccountCredentials,path: String,params: Map<String,String> = emptyMap(),body: ByteArray? = null,gzip: Boolean=false,
        responseLimit: Int = DEFAULT_RESPONSE_LIMIT,
        beforeExecute: () -> Unit = {},
        onGatewayLogin: ((String?) -> Unit)? = null): JSONObject {
        checkCookie(credentials.cookie)
        if (!validIdentifier(credentials.deviceId) || !validIdentifier(credentials.installId))
            throw AccountProtocolException("账号设备身份无效，请重新登录", requiresLogin = true)
        val followingBase = when (path) {
            FollowingProtocol.LIST -> followingListBase
            FollowingProtocol.ACTION -> followingActionBase
            else -> null
        }
        // Follow actions keep the same account profile as their list read.
        val videoWrite = body != null && followingBase == null
        val device=VendorConstants.device.toMutableMap().apply {
            putAll(credentials.device); put("device_id",credentials.deviceId); put("iid",credentials.installId)
            for(key in listOf("version_code","manifest_version_code","update_version_code","pv_player")) put(key,if(videoWrite) "73932" else "72232")
            put("version_name",if(videoWrite) "7.3.9.32" else "7.2.2.32")
        }
        val wireBody=if(gzip && body!=null) java.io.ByteArrayOutputStream().apply {
            java.util.zip.GZIPOutputStream(this).use { it.write(body) }
        }.toByteArray() else body
        val signed=Signer(device=device).sign((followingBase ?: apiBase).resolve(path)!!.toString(),VendorConstants.queryDevice(device)+params,wireBody)
        val cookie = appRequestCookie(credentials)
        val request=Request.Builder().url(signed.url).header("Cookie",cookie)
        signed.headers.forEach { (k,v)->request.header(k,v) }
        if(wireBody!=null) request.post(wireBody.toRequestBody("application/json; charset=utf-8".toMediaType()).oneShot())
        if(gzip) request.header("Content-Encoding","gzip")
        if (followingBase != null) FollowingProtocol.configure(request, cookie, device, body != null)
        return transport.execute(request.build(), beforeExecute) { response ->
            val gatewayLogin = safeGatewayLogin(response.header("X-Tt-Agw-Login"))
            onGatewayLogin?.invoke(gatewayLogin)
            val text = try { cloudResponse(response, responseLimit) } catch (error: AccountProtocolException) {
                if (!error.emptyResponse) throw error
                // 空响应只报固定阶段与传输结果，不带请求地址、账号、Cookie 或设备身份（同步自 hongguoTV 3d319a6）。
                val stage = when (path) {
                    "/reading/user/info/v1/" -> "账号资料"
                    "/reading/bookapi/read_progress/list/v1/" -> "云端历史列表"
                    "/reading/bookapi/multi-detail/v1/" -> "云端剧集资料"
                    else -> "账号"
                }
                val detail = error.message.orEmpty().substringAfter('（', "").substringBefore('）')
                throw AccountProtocolException("${stage}接口返回空响应${if (detail.isEmpty()) "" else "（$detail）"}，可刷新重试；持续失败可尝试重新登录",
                    emptyResponse = true)
            }
            val json=parseObject(text)
            if (followingBase != null) return@execute FollowingProtocol.validate(json)
            val code=json.optInt("code",-1)
            if(code!=0) throw AccountProtocolException("账号接口不可用（错误码 $code），请重新登录或稍后重试", code, code == 1003,
                diagnostic = if (onGatewayLogin != null) appProfileDiagnostic(json, credentials, gatewayLogin) else null,
                businessRefusal = true)
            json
        }
    }

    internal fun isFollowing(credentials: AccountCredentials, id: String, beforeExecute: () -> Unit) =
        FollowingProtocol.contains(id) { cursor ->
            json(credentials, FollowingProtocol.LIST,
                mapOf("action_channel" to "9", "count" to "20", "cursor_str" to cursor), beforeExecute = beforeExecute)
        }

    internal fun setFollowing(credentials: AccountCredentials, id: String, add: Boolean, beforeExecute: () -> Unit) {
        json(credentials, FollowingProtocol.ACTION, body = FollowingProtocol.body(id, add), beforeExecute = beforeExecute)
    }
    /** Returns the website profile's name and avatar, used when the app profile has none. */
    private fun validateWebsite(credentials: AccountCredentials): WebsiteProfile = verifyAccountStage(AccountVerificationStage.WEBSITE) {
        checkCookie(credentials.cookie)
        val url = websiteBase.resolve("/passport/account/info/v2/")!!.newBuilder()
            .addQueryParameter("aid", "513755").addQueryParameter("passport_jssdk_version", "3.4.10")
            .addQueryParameter("passport_jssdk_type", "normal").addQueryParameter("account_sdk_source", "web")
            .addQueryParameter("is_from_ttaccountsdk", "1").addQueryParameter("language", "zh").build()
        val request = Request.Builder().url(url).header("Cookie", credentials.cookie)
            .header("User-Agent", WebLogin.USER_AGENT)
            .header("Referer", websiteBase.toString()).header("Origin", websiteBase.toString().trimEnd('/'))
            .header("Accept", "application/json, text/javascript")
        passportCsrfToken(credentials.cookie)?.let { request.header("x-tt-passport-csrf-token", it) }
        transport.execute(request.build()) { response ->
            val reply = parseObject(cloudResponse(response))
            if (reply.str("message") != "success") {
                val data = reply.optJSONObject("data") ?: reply
                val code = data.optInt("error_code", -1)
                val expired = code in setOf(13, 1003)
                throw AccountProtocolException(if (expired) "官网登录会话已失效，请重新登录（错误码 $code）"
                    else "官网登录态未通过验证（错误码 $code）", code, expired)
            }
            validateWebsiteSession(reply)
            val data = reply.optJSONObject("data") ?: JSONObject()
            WebsiteProfile(ProfileRules.displayName(data), ProfileRules.avatarUrl(data))
        }
    }
    /** [onWebsite] receives the verified website profile before the app profile is requested. */
    fun profile(credentials: AccountCredentials, onWebsite: (WebsiteProfile) -> Unit = {}): CloudProfile {
        val website = if (credentials.source == AccountCredentialSource.WEBSITE) validateWebsite(credentials).also(onWebsite) else WebsiteProfile()
        return verifyAccountStage(AccountVerificationStage.PROFILE) {
            var gatewayLogin: String? = null
            val reply = json(credentials,"/reading/user/info/v1/", onGatewayLogin = { gatewayLogin = it })
            val data = reply.optJSONObject("data") ?: throw AccountProtocolException(
                if (credentials.source == AccountCredentialSource.WEBSITE) "官网登录已确认，但红果未返回账号资料，请稍后重试"
                else "红果 App 登录态未返回账号资料，请重新验证",
                diagnostic = appProfileDiagnostic(reply, credentials, gatewayLogin))
            val id=businessAccountId(data.opt("biz_user_id"))
            // Preserve the existing numeric contract. Newly supported opaque account IDs also
            // require the current self-profile response's positive gateway authentication signal.
            if(id == null || id == credentials.deviceId || id == credentials.installId ||
                (!validIdentifier(id) && gatewayLogin != "1"))
                throw AccountProtocolException(
                    if (credentials.source == AccountCredentialSource.WEBSITE) "官网会话已确认，红果 App 尚未确认账号授权，请稍后重试连接"
                    // A valid session on a number that never opened the official App has no business account (hongguoTV 0.1.18).
                    else if (data.opt("biz_user_id").let { it == null || it === JSONObject.NULL || (it is String && it.isBlank()) })
                        "该账号还没有红果账号资料，请先用官方红果 App 登录一次后再试"
                    else "红果 App 登录态未返回有效账号身份，请确认登录态及对应设备资料",
                    diagnostic = appProfileDiagnostic(reply, credentials, gatewayLogin))
            CloudProfile(id, data.str("user_name").ifBlank { website.nickname ?: "红果用户" },
                ProfileRules.avatarUrl(data) ?: website.avatarUrl.orEmpty())
        }
    }
    fun history(credentials: AccountCredentials): List<CloudProgress> {
        val data=json(credentials,"/reading/bookapi/read_progress/list/v1/",mapOf("book_types" to "2","limit" to "50"))
        val rows=data.optJSONArray("video_data") ?: data.optJSONObject("data")?.optJSONArray("video_data")
            ?: throw IOException("云端历史数据格式已变化")
        val progress=parseProgress(rows)
        if(progress.isEmpty()) return emptyList()
        val details=json(credentials,"/reading/bookapi/multi-detail/v1/",mapOf("book_id" to progress.map { it.series.id }.joinToString(","),"book_type" to "2"),
            responseLimit = DETAIL_RESPONSE_LIMIT)
            .optJSONArray("data") ?: throw IOException("云端剧集资料格式已变化")
        val series=details.objects().associate { row ->
            row.str("book_id") to Series(row.str("book_id"),row.str("book_name"),cleanUrl(row.str("thumb_url")),row.str("abstract"),episodeBadge(row))
        }
        return progress.map { it.copy(series=series[it.series.id] ?: it.series.copy(title="剧集 ${it.series.id}")) }
    }
    /** Watch records. Upstream reference: jackotom/hongguo-drama 5.6 account-session.js parseHistory. */
    fun readHistory(credentials: AccountCredentials): List<CloudProgress> {
        val records=parseReadHistory(json(credentials,"/reading/bookapi/read_history/list/v1/",mapOf("book_type" to "2","limit" to "0","offset" to "0",
            "last_min_read_timestamp_ms" to "0","full_field" to "true","is_first_load" to "true","query_soft_deleted" to "false")))
        val details=detailRows(credentials,records.map { it.series.id })
        return records.map { it.copy(series=detailedSeries(details[it.series.id],it.series)) }
    }
    /** The endpoint intermittently answers with an empty body, so one read is repeated once.
     *  Protocol reference: charlie901208/HGTV accountLikes.
     */
    fun likes(credentials: AccountCredentials): List<CloudLike> {
        val params=mapOf("count" to "50","object_type_list" to "6,15,10","offset" to "0","action_type" to "3")
        val raw=try { json(credentials,"/reading/ugc/action/mget/v1/",params) }
            catch (problem: AccountProtocolException) {
                if (problem.requiresLogin) throw problem
                json(credentials,"/reading/ugc/action/mget/v1/",params)
            }
        val likes=parseLikes(raw)
        val details=detailRows(credentials,likes.map { it.series.id })
        return likes.map { it.copy(series=detailedSeries(details[it.series.id],it.series)) }
    }
    /** List rows often carry a synopsis as the title or nothing at all, so names come from the detail batch.
     *  Only an expired session stops the read: without details the list still shows.
     *  If a batch fails (oversize/transient refusal/timeout), split once down to smaller chunks before giving up.
     */
    private fun detailRows(credentials: AccountCredentials, ids: List<String>, depth: Int = 0): Map<String, JSONObject> {
        if (ids.isEmpty()) return emptyMap()
        return try {
            json(
                credentials,
                "/reading/bookapi/multi-detail/v1/",
                mapOf("book_id" to ids.joinToString(","), "book_type" to "2"),
                responseLimit = DETAIL_RESPONSE_LIMIT,
            ).optJSONArray("data")?.objects().orEmpty()
                .associateBy { it.str("book_id").ifBlank { it.str("series_id") } }
                .filterKeys { it.isNotEmpty() }
        } catch (problem: AccountProtocolException) {
            if (problem.requiresLogin) throw problem
            if (ids.size > 1 && depth < 2) {
                val mid = ids.size / 2
                detailRows(credentials, ids.subList(0, mid), depth + 1) +
                    detailRows(credentials, ids.subList(mid, ids.size), depth + 1)
            } else {
                emptyMap()
            }
        }
    }
    private fun detailedSeries(row: JSONObject?,fallback: Series): Series {
        if(row==null) return fallback
        // Detail rows answer under either naming scheme; a missing field must never erase what the list row carried.
        return fallback.copy(title=row.str("book_name").ifBlank { row.str("series_title") }.ifBlank { fallback.title },
            cover=cleanUrl(row.str("thumb_url").ifBlank { row.str("series_cover_url") }.ifBlank { row.str("series_cover") }).ifBlank { fallback.cover },
            description=row.str("abstract").ifBlank { fallback.description },badge=episodeBadge(row).ifBlank { fallback.badge })
    }
    /** Protocol reference: charlie901208/HGTV AccountParser.profile. */
    fun stats(credentials: AccountCredentials): CloudStats {
        val data=json(credentials,"/reading/user/basic_info/get/v1/").optJSONObject("data") ?: return CloudStats()
        fun count(key: String) = if (data.has(key) && !data.isNull(key)) data.optInt(key).coerceAtLeast(0) else null
        return CloudStats(count("follow_user_num"),count("fans_num"),count("recv_digg_num"),data.str("author_desc").trim().take(200))
    }
    /** Read-only video shelf.
     * Current official clients read the light `video/list` shelf; on accounts moved to that logic `video/info`
     * answers code 0 with `data: null` (seen 2026-11-11, issue #6). Rows carry only ids and times, so names come
     * from the detail batch. `video/info` (charlie901208/HGTV AccountParser.favorites) stays as the fallback
     * when the light list fails or is empty, for accounts still on the old logic.
     */
    fun favoriteShelf(credentials: AccountCredentials): FavoriteShelf {
        val light = try { parseFavoriteList(json(credentials,"/reading/bookapi/bookshelf/video/list/v1/")) }
            catch (problem: AccountProtocolException) { if (problem.requiresLogin) throw problem; null }
            catch (cancelled: java.io.InterruptedIOException) { throw cancelled }
            catch (_: IOException) { null }
        if (light != null && (light.isNotEmpty() || !light.complete)) return light
        val legacy = json(credentials, "/reading/bookapi/bookshelf/video/info/v1/")
        // Only an explicit null means this account uses the light shelf alone.
        // A failed or malformed legacy read must not confirm removal on an old account.
        if (light != null && legacy.has("data") && legacy.isNull("data")) return light
        return parseFavorites(legacy)
    }

    /** Only the verified current profile can be the target of a folder detail read. */
    internal fun favoriteFolders(credentials: AccountCredentials, ownerId: String, shelf: List<CloudFavorite>): List<FavoriteFolder> {
        require(validBusinessAccountId(ownerId))
        return FavoriteFolderReader(ownerId, shelf) { path, request ->
            json(credentials, path, body = request.toString().toByteArray(), gzip = true)
        }.read()
    }

    fun favorites(credentials: AccountCredentials): FavoriteShelf {
        val shelf = favoriteShelf(credentials)
        val missing = shelf.take(FAVORITE_DETAIL_LIMIT)
            .filter { it.series.title.isBlank() || it.series.title == "剧集 ${it.series.id}" || it.series.cover.isBlank() }
            .map { it.series.id }
        if (missing.isEmpty()) return shelf
        val details = missing.chunked(DETAIL_BATCH_SIZE)
            .fold(emptyMap<String,JSONObject>()) { all, ids -> all + detailRows(credentials, ids) }
        return shelf.withDetails { detailedSeries(details[it.id], it) }
    }
    /** Video shelf only (novel bookshelf/add can acknowledge without changing video favorites).
     * Protocol reference: HGTV videoShelf public request model.
     * No automatic retry: callers must read the shelf back before reporting success.
     */
    fun setFavorite(credentials: AccountCredentials, seriesId: String, add: Boolean, bookType: Int = 2) {
        require(validIdentifier(seriesId) && bookType > 0) { "收藏条目无效" }
        val entry=JSONObject().put("book_id",seriesId).put("book_type", if (add) 2 else bookType)
            .put("modify_time",System.currentTimeMillis()).put("video_shelf_operate_type",if(add) 0 else 1)
        if(!add) entry.put("group_name","")
        val body=JSONObject().put("is_cancelled",false).put("update_bookshelf_video_list",JSONArray().put(entry))
        if(add) body.put("shark_extra",JSONObject().put("enter_from","MainActivity")
            .put("previous_page","").put("page_list","MainActivity").put("is_active_behavior","true").put("inactive_type","0"))
        json(credentials,"/reading/bookapi/bookshelf/video/update/v",body=body.toString().toByteArray(),gzip=true)
    }
    /** Protocol reference: charlie901208/HGTV feat/phone-login, accountReserves.
     * Keep the two upstream categories separate; an unpublished series is never playable.
     * A regular shelf refresh fetches up to 100 items. Confirmation reads every page or throws.
     */
    fun reservations(credentials: AccountCredentials, online: Boolean, requireComplete: Boolean = false): List<CloudReservation> {
        val collected = ArrayList<CloudReservation>()
        val seen = LinkedHashSet<String>()
        val pageSize = 20
        val pageLimit = if (requireComplete) 50 else 5
        var offset = 0
        var page = 0
        var sessionId = ""
        while (page < pageLimit) {
            val raw = try {
                json(credentials,"/reading/user/subscribe/list/v0/",mapOf(
                    "offset" to offset.toString(),"limit" to pageSize.toString(),"is_online" to online.toString(),"tab_type" to "13",
                    "subscribe_order_type" to "0","swipe_type" to "0","need_calendar_schema" to "false","subscribe_offset" to offset.toString()) +
                    sessionId.takeIf { it.isNotEmpty() }?.let { mapOf("session_id" to it) }.orEmpty())
            } catch (problem: AccountProtocolException) {
                if (requireComplete || page == 0 || problem.requiresLogin) throw problem
                break
            } catch (error: IOException) {
                if (requireComplete || page == 0) throw error
                break
            }
            val data = raw.optJSONObject("data") ?: throw IOException("预约数据格式已变化，请稍后重试")
            val count = reservationItems(data).length()
            val pageRows = parseReservations(raw, online)
            if (requireComplete && count != pageRows.size) throw IOException("预约列表中有无法核对的条目")
            var added = 0
            for (row in pageRows) {
                if (seen.add(row.itemId.ifBlank { row.series.id })) {
                    collected.add(row)
                    added++
                }
            }
            val hasMore = data.opt("has_more") as? Boolean
            if (requireComplete && data.has("has_more") && !data.isNull("has_more") && hasMore == null) {
                throw IOException("预约列表分页格式已变化")
            }
            if (hasMore == false || (hasMore == null && count < pageSize)) break
            val nextOffset = data.optInt("next_offset", -1)
            if (added == 0 || (hasMore == true && nextOffset <= offset)) {
                if (requireComplete) throw IOException("预约列表分页未完整返回")
                break
            }
            sessionId = data.str("session_id").ifEmpty { sessionId }
            offset = if (nextOffset > offset) nextOffset else offset + pageSize
            page++
        }
        if (requireComplete && page == pageLimit) throw IOException("预约列表分页未完整返回")
        val rows = collected.toList()
        if (!online) {
            var enriched = 0
            return rows.map { row ->
                if (row.publishAt > 0 || row.publishText.isNotBlank() || enriched >= 12) return@map row
                val rawId = row.series.id.removePrefix("reservation:")
                if (!rawId.matches(Regex("[0-9]{1,30}"))) return@map row
                enriched++
                val release = runCatching { com.hongguo.api.service.Client.upcomingRelease(rawId, row.series.title) }.getOrNull()
                    ?: return@map row
                val text = (release["text"] as? String).orEmpty().trim()
                val stamp = (release["publish_at"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                if (text.isEmpty() && stamp == 0L) row
                else row.copy(publishAt = if (stamp > 0L) stamp else row.publishAt, publishText = text.ifEmpty { row.publishText })
            }
        }
        val missing=rows.filter { EpisodeSummary.total(it.series.badge)==0 }.map { it.series.id }
        if(missing.isEmpty()) return rows
        // Optional batch metadata: its failure must not hide a valid reservation list.
        val totals=runCatching {
            detailRows(credentials, missing).mapValues { (_, obj) -> episodeBadge(obj) }
        }.getOrDefault(emptyMap())
        return rows.map { row -> totals[row.series.id]?.takeIf { it.isNotBlank() }?.let { row.copy(series=row.series.copy(badge=it)) } ?: row }
    }
    /** SearchUncoverSubscribeRequest fields come from the official RPC model.
     * code=0 only acknowledges the write; account-list confirmation is a separate operation.
     */
    fun reserve(credentials: AccountCredentials,work: RelatedWork) {
        require(work.upcoming && work.series.id.matches(Regex("[0-9]{1,19}")))
        if (work.reservationOrigin == ReservationOrigin.DRAMA_CALENDAR) {
            return updateDramaCard(credentials, work.series.id, subscribe = true)
        }
        val id=java.math.BigInteger(work.series.id)
        val body=JSONObject().put("item_id",id).put("item_type",3).put("op_type",1)
            .put("subscribe_source",0).toString().toByteArray()
        json(credentials,"/reading/bookapi/search/uncover_subscribe/v1/",body=body,gzip=true)
    }

    private fun updateDramaCard(credentials: AccountCredentials, itemId: String, subscribe: Boolean) {
        val id = requireNotNull(dramaCalendarId(itemId)) { "预约编号无效" }
        val page = "UpcomingCalendarContent"
        val source = JSONObject().put("enter_from", page).put("previous_page", "").put("page_list", page)
        val body = JSONObject().put("item_id", id).put("item_type", SHORT_PLAY)
            .put("op_type", if (subscribe) 1 else 2).put("wish_list_all_del", 0).put("shark_param", source)
        json(credentials, "/reading/bookapi/search/uncover_subscribe/v", body = body.toString().toByteArray(), gzip = true)
    }

    fun cancelReservation(credentials: AccountCredentials, reservation: CloudReservation,
                          origin: ReservationOrigin = ReservationOrigin.DEFAULT) {
        require(reservation.itemId.isNotBlank()) { "预约记录缺少可取消的编号" }
        if (origin == ReservationOrigin.DRAMA_CALENDAR && !reservation.online &&
            (reservation.itemType == null || reservation.itemType == SHORT_PLAY) && dramaCalendarId(reservation.itemId) != null) {
            return updateDramaCard(credentials, reservation.itemId, subscribe = false)
        }
        val body = JSONObject().put("item_id", JSONArray().put(reservation.itemId))
            .put("all_select", false).put("not_del_item_id", JSONArray())
            .put("is_online", reservation.online).put("tab_type", 13)
        val data = json(credentials, RESERVATION_DELETE_PATH, body = body.toString().toByteArray())
            .optJSONObject("data")
        if (data != null && data.has("del_fail_list") && !data.isNull("del_fail_list")) {
            val failures = data.optJSONArray("del_fail_list") ?: throw IOException("取消预约结果格式已变化")
            if (failures.length() > 0) throw AccountProtocolException("红果未取消这项预约", businessRefusal = true)
        }
    }
    fun upload(credentials: AccountCredentials,progress: CloudProgress,episodeCount: Int) {
        require(progress.series.id.matches(Regex("[0-9]{1,30}")) && progress.episodeId.matches(Regex("[0-9]{1,30}")))
        require(progress.episodeIndex in 0 until Int.MAX_VALUE) { "分集位置无效" }
        val entry=JSONObject().put("book_id",progress.series.id).put("item_id",progress.episodeId)
            .put("vid_index",progress.episodeIndex+1).put("current_play_time",progress.position.coerceAtLeast(0))
            .put("current_total_time",progress.duration.coerceAtLeast(0)).put("episode_count",episodeCount.coerceAtLeast(0))
            .put("read_timestamp_ms",progress.updatedAt.coerceAtLeast(0)).put("book_type",2)
            .put("progress_rate",if(progress.duration>0) (progress.position.toDouble()/progress.duration).coerceIn(0.0,1.0).toString() else "0")
            .put("player_cumulative_total_duration",progress.position.coerceAtLeast(0))
        val body=JSONObject().put("books",JSONArray().put(entry)).put("write_mode",1).toString().toByteArray()
        json(credentials,"/reading/bookapi/read_progress/upload/v1/",body=body)
    }
    companion object {
        private const val SHORT_PLAY = 1
        private const val RESERVATION_DELETE_PATH = "/reading/user/subscribe/delete/v0/"
        private const val FAVORITE_DETAIL_LIMIT = 200
        private const val DETAIL_BATCH_SIZE = 20
        private const val DEFAULT_RESPONSE_LIMIT = 2 * 1024 * 1024
        private const val DETAIL_RESPONSE_LIMIT = 8 * 1024 * 1024
        fun parseFavoriteList(raw: JSONObject) = parseShelf(raw, legacy = false)
        fun parseFavorites(raw: JSONObject) = parseShelf(raw, legacy = true)

        /** The light list and legacy shelf share a write identity. The legacy video can be a preview. */
        private fun parseShelf(raw: JSONObject, legacy: Boolean): FavoriteShelf {
            val data = raw.optJSONObject("data") ?: throw IOException("账户收藏数据格式已变化")
            if (!data.has("video_shelf_info")) throw IOException("账户收藏列表格式已变化")
            val rows = if (data.isNull("video_shelf_info")) JSONArray() else data.optJSONArray("video_shelf_info")
                ?: throw IOException("账户收藏列表格式已变化")
            var incomplete = data.optBoolean("has_more") || data.optInt("has_more") == 1
            val ambiguous = mutableSetOf<String>()
            val found = linkedMapOf<String, CloudFavorite>()

            fun JSONObject.identifier(key: String): String? {
                val exact = str("${key}_str").takeIf(::validIdentifier)
                val rawId = str(key).takeIf(::validIdentifier)
                if (exact != null && rawId != null && exact != rawId) {
                    ambiguous.add(exact)
                    ambiguous.add(rawId)
                }
                return exact ?: rawId
            }

            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index)
                if (row == null) {
                    incomplete = true
                    continue
                }
                val video = row.optJSONObject("video_data") ?: row
                val contentType = row.str("content_type").ifBlank { video.str("content_type") }
                // A single upload (1001) may reference an album without being the album itself.
                val album = when (contentType) {
                    "1003" -> row.identifier("album_id") ?: (video.optJSONObject("album_info")
                        ?: row.optJSONObject("album_info"))?.identifier("album_id") ?: video.identifier("album_id")
                    "" -> row.identifier("album_id")
                    else -> null
                }
                val series = row.identifier("series_id")
                val book = row.identifier("book_id")
                val id = series ?: book ?: album ?: video.identifier("series_id") ?: video.identifier("book_id")
                if (id == null) {
                    incomplete = true
                    continue
                }
                if (book != null && book != id) ambiguous.addAll(listOf(id, book))
                if (contentType == "1003" && album != null && album != id) ambiguous.addAll(listOf(id, album))
                // book_type belongs to the shelf. Never substitute the catalogue content_type.
                val type = row.str("book_type").toIntOrNull()?.takeIf { it > 0 }
                if (!row.isNull("book_type") && type == null) ambiguous.add(id)
                val previous = found[id]
                if (previous?.bookType != null && type != null && previous.bookType != type) ambiguous.add(id)
                val collected = row.optLong("collect_time").takeIf { it > 0 } ?: row.optLong("last_operate_time")
                val stamp = if (collected in 1..9999999999L) collected * 1000 else collected.coerceAtLeast(0)
                val item = if (legacy) legacyFavorite(id, row, video) else Series(id, "剧集 $id")
                val latest = if (previous != null && previous.collectedAt >= stamp) previous else CloudFavorite(item, stamp)
                found[id] = latest.copy(bookType = type ?: previous?.bookType)
            }
            return FavoriteShelf(found.values.sortedByDescending { it.collectedAt }, incomplete, ambiguous)
        }

        private fun legacyFavorite(id: String, row: JSONObject, video: JSONObject): Series {
            val title = row.str("series_title").ifBlank { video.str("title") }.ifBlank { row.str("book_name") }.ifBlank { "剧集 $id" }
            val cover = row.str("series_cover_url").ifBlank { video.str("cover") }.ifBlank { video.str("cover_url") }
                .ifBlank { video.str("thumb_url") }.ifBlank { row.str("thumb_url") }
            val tags = runCatching { JSONArray(row.str("category_schema")).objects().map { it.str("name") }
                .filter(String::isNotBlank).take(5).joinToString(" · ") }.getOrDefault("").ifBlank { video.str("category") }
            val summary = row.str("series_intro").ifBlank { video.str("video_desc") }.ifBlank { row.str("abstract") }
            return Series(id, title, cleanUrl(cover), summary, episodeBadge(video, row), tags)
        }

        private fun episodeBadge(vararg rows: JSONObject): String {
            fun JSONObject.count(key: String) = str(key).toIntOrNull()?.takeIf { it > 0 }
            // #162: drama_chapter_number can be 300 even after a series ends at 167.
            // Check both levels of legacy shelf rows for the published count first.
            val count = rows.firstNotNullOfOrNull { it.count("chapter_number") }
                ?: rows.firstNotNullOfOrNull { it.count("episode_cnt") ?: it.count("episode_count") }
                ?: return ""
            return "全 $count 集"
        }
        internal fun parseLikes(raw: JSONObject): List<CloudLike> {
            val rows=raw.optJSONObject("data")?.optJSONArray("mixed_data_list") ?: return emptyList()
            return rows.objects().mapNotNull { row ->
                val video=row.optJSONObject("video_data") ?: row.optJSONObject("book_data") ?: return@mapNotNull null
                val id=video.str("series_id").ifEmpty { row.str("series_id") }.ifEmpty { row.str("book_id") }
                val title=row.str("series_title").ifEmpty { video.str("title") }.ifEmpty { row.str("book_name") }
                if(!id.matches(Regex("[0-9]{1,30}")) || title.isBlank()) return@mapNotNull null
                val cover=row.str("series_cover_url").ifEmpty { video.str("cover") }.ifEmpty { video.str("cover_url") }.ifEmpty { video.str("thumb_url") }
                val count=video.optInt("episode_cnt").takeIf { it>0 } ?: video.optInt("episode_count").takeIf { it>0 } ?: row.optInt("episode_cnt").coerceAtLeast(0)
                val at=video.optLong("user_digg_timestamp_ms").takeIf { it>0 } ?: (video.optLong("create_time")*1000).coerceAtLeast(0)
                CloudLike(Series(id,title,cleanUrl(cover),row.str("series_intro").ifEmpty { video.str("video_desc") },if(count>0) "全 $count 集" else ""),at)
            }.distinctBy { it.series.id }.sortedByDescending { it.likedAt }
        }
        internal fun parseReadHistory(raw: JSONObject): List<CloudProgress> {
            val rows=raw.optJSONObject("data")?.optJSONArray("data_list") ?: raw.optJSONArray("data_list")
                ?: throw AccountProtocolException("云端观看记录格式已变化")
            return rows.objects().mapNotNull { row ->
                if(row.optBoolean("is_delete")) return@mapNotNull null
                val id=row.str("book_id_str").ifEmpty { row.str("book_id") }.ifEmpty { row.str("series_id") }
                val episode=row.str("vid").ifEmpty { row.str("item_id") }
                if(!id.matches(Regex("[0-9]{1,30}")) || !episode.matches(Regex("[0-9]{1,30}"))) return@mapNotNull null
                val stamp=row.optLong("read_timestamp_ms").takeIf { it>0 } ?: row.optLong("last_watch_time")
                val count=row.optInt("episode_cnt").takeIf { it>0 } ?: row.optInt("episode_count").coerceAtLeast(0)
                val title=row.str("series_title").ifEmpty { row.str("book_name") }.ifBlank { "剧集 $id" }
                val cover=row.str("series_cover_url").ifEmpty { row.str("thumb_url") }.ifEmpty { row.str("cover") }
                CloudProgress(Series(id,title,cleanUrl(cover)),episode,(row.optInt("vid_index")-1).coerceAtLeast(0),
                    (row.optLong("current_play_position").takeIf { it>0 } ?: row.optLong("current_play_time")).coerceAtLeast(0),
                    (row.optLong("duration").takeIf { it>0 } ?: row.optLong("current_total_time")).coerceAtLeast(0),
                    (if(stamp in 1 until 10_000_000_000L) stamp*1000 else stamp).coerceAtLeast(0),count)
            }.groupBy { it.series.id }.values.map { same -> same.maxBy { it.updatedAt } }.sortedByDescending { it.updatedAt }.take(50)
        }
        private fun reservationItems(data: JSONObject): JSONArray {
            // A null list is the upstream's empty category; missing/non-array data is an error.
            if(!data.has("subscribe_items")) throw IOException("预约列表格式已变化，请稍后重试")
            return if(data.isNull("subscribe_items")) JSONArray() else data.optJSONArray("subscribe_items")
                ?: throw IOException("预约列表格式已变化，请稍后重试")
        }

        fun parseReservations(raw: JSONObject,online: Boolean): List<CloudReservation> {
            val data=raw.optJSONObject("data") ?: throw IOException("预约数据格式已变化，请稍后重试")
            val rows=reservationItems(data)
            val result=rows.objects().mapNotNull { row ->
                val video=row.optJSONObject("subscribe_data") ?: row.optJSONObject("video_data") ?: row
                val itemId = (row.opt("item_id_str") as? String)?.trim()?.takeIf(::validIdentifier) ?: run {
                    when (val item = row.opt("item_id")) {
                        is String -> item
                        is Number -> item.toString()
                        else -> ""
                    }
                }
                val itemType = if (row.isNull("item_type")) null else row.str("item_type").toIntOrNull() ?: -1
                val seriesId=video.str("series_id").ifBlank { row.str("series_id") }.ifBlank { row.str("book_id") }
                // Unpublished entries use a flat reservation item, without a playable series ID.
                // Namespace that key so it can never be mistaken for a playback ID.
                val id=if(seriesId.matches(Regex("[0-9]{1,30}"))) seriesId
                    else if(!online && video===row && itemId.matches(Regex("[0-9]{1,30}"))) "reservation:"+itemId
                    else return@mapNotNull null
                val title=row.str("series_title").ifBlank { video.str("title") }.ifBlank { video.str("book_name") }.ifBlank { row.str("name") }
                if(title.isBlank()) return@mapNotNull null
                if(row.has("is_online") && row.optBoolean("is_online")!=online) return@mapNotNull null
                val cover=row.str("series_cover_url").ifBlank { video.str("cover") }.ifBlank { video.str("cover_url") }.ifBlank { video.str("thumb_url") }
                val rawStamp = listOf(
                    row.optLong("schedule_publish_time"), video.optLong("schedule_publish_time"),
                    row.optLong("expected_publish_time"), video.optLong("expected_publish_time"),
                    row.optLong("publish_time"), video.optLong("publish_time"),
                    row.optLong("online_time"), video.optLong("online_time"),
                ).firstOrNull { it > 0L } ?: 0L
                val stamp = rawStamp.coerceAtLeast(0).let { if (it in 1..9999999999L) it * 1000 else it }
                val publishText = listOf(
                    row.str("expected_rec_text"), video.str("expected_rec_text"),
                    row.str("sub_info"), video.str("sub_info"),
                    row.str("release_time_text"), video.str("release_time_text"),
                    row.str("online_time_text"), video.str("online_time_text"),
                ).firstOrNull { it.isNotBlank() }.orEmpty()
                val series=Series(id,title,cleanUrl(cover),video.str("video_desc").ifBlank { row.str("abstract") }.ifBlank { row.str("item_desc") },if(online) episodeBadge(video).ifBlank { episodeBadge(row) }.ifBlank { "已上线" } else "待上线",video.str("category"))
                CloudReservation(series, online, stamp, publishText, itemId, itemType)
            }
            if(rows.length()>0 && result.isEmpty()) throw IOException("预约条目格式已变化，请稍后重试")
            return result
        }
        fun parseProgress(rows: JSONArray): List<CloudProgress> {
            val parsed = rows.objects().mapNotNull { row ->
            val id=row.str("series_id").ifEmpty { row.str("book_id") }; val episode=row.str("vid")
            if(!id.matches(Regex("[0-9]{1,30}")) || !episode.matches(Regex("[0-9]{1,30}"))) return@mapNotNull null
            val stamp=row.optLong("last_watch_time").let { if(it in 1..9999999999L) it*1000 else it }
            CloudProgress(Series(id,""),episode,(row.optInt("vid_index",1)-1).coerceAtLeast(0),
                row.optLong("current_play_time").coerceAtLeast(0),row.optLong("current_total_time").coerceAtLeast(0),stamp,row.optInt("episode_count").coerceAtLeast(0))
            }.sortedByDescending { it.updatedAt }.distinctBy { it.series.id }
            if (rows.length() > 0 && parsed.isEmpty()) throw AccountProtocolException("云端历史条目格式已变化")
            return parsed
        }
    }
}
