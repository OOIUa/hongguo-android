package com.hongguo.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountCredentialSource
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.DeviceRegister
import com.hongguo.account.protocol.FavoriteFolder
import com.hongguo.account.protocol.FollowingProtocol
import com.hongguo.account.protocol.ProfileRules
import com.hongguo.account.protocol.WebsiteProfile
import com.hongguo.account.protocol.validBusinessAccountId
import com.hongguo.android.LibraryCodec
import com.hongguo.android.LibrarySnapshot
import com.hongguo.api.util.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Closed set of local diagnostics. Provider messages and snapshot contents must stay private. */
internal enum class AccountReadStage(val hint: String) {
    FILE("暂时无法读取账号文件"),
    KEYSTORE("设备密钥暂不可用"),
    INTEGRITY("账号文件校验未通过"),
    CONTENT("无法识别账号文件内容"),
}

internal class AccountReadFailure(val stage: AccountReadStage) : IOException(stage.hint)

/** Private account and installation files, encrypted and synchronously committed. */
internal class AccountStore(context: Context, private val keyAlias: String = KEY_ALIAS) : AccountPersistence {
    private val directory = context.applicationContext.noBackupFilesDir
    private val file = AtomicFile(File(directory, "hongguo-account.enc"))
    private val smsDeviceFile = AtomicFile(File(directory, "hongguo-sms-device.enc"))
    private var accountReadFailed = false

    override fun load(): AccountDisk = synchronized(LOCK) {
        try {
            val result = read(file, AAD, MAX_BYTES)?.let {
                try { AccountDiskCodec.decode(it) }
                catch (_: Exception) { throw AccountReadFailure(AccountReadStage.CONTENT) }
            } ?: AccountDisk()
            accountReadFailed = false
            result
        } catch (error: Exception) {
            accountReadFailed = true
            throw (error as? AccountReadFailure ?: AccountReadFailure(AccountReadStage.FILE))
        }
    }

    override fun save(value: AccountDisk) = synchronized(LOCK) {
        // A failed initial read must not turn a later cooldown/cache write into a session reset.
        if (accountReadFailed) throw IOException("请先重新读取本机账号资料")
        write(file, AAD, MAX_BYTES, AccountDiskCodec.encode(value))
    }

    fun smsDeviceRegistration(register: () -> DeviceRegister.Registered?) = SmsDeviceRegistration(
        read = { synchronized(LOCK) { read(smsDeviceFile, SMS_DEVICE_AAD, MAX_SMS_DEVICE_BYTES) } },
        write = { synchronized(LOCK) { write(smsDeviceFile, SMS_DEVICE_AAD, MAX_SMS_DEVICE_BYTES, it) } },
        register = register,
    )

    // File.exists() also returns false on access errors. Only a confirmed absence of both
    // the base and the pre-Android 11 AtomicFile backup means there is no committed snapshot.
    private fun missing(file: AtomicFile) = Files.notExists(file.baseFile.toPath()) &&
        Files.notExists(File(file.baseFile.path + ".bak").toPath())

    private fun read(file: AtomicFile, aad: ByteArray, maxBytes: Int): String? {
        val stream = try {
            file.openRead()
        } catch (error: FileNotFoundException) {
            if (missing(file)) return null
            throw error
        }
        val encoded = stream.use { input ->
            val result = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (result.size() + count > maxBytes) throw IOException("账号文件过大")
                result.write(buffer, 0, count)
            }
            result.toByteArray()
        }
        if (encoded.size < 32 || encoded[0] != VERSION) throw AccountReadFailure(AccountReadStage.CONTENT)
        return try {
            val keys = keyStore()
            val dedicated = accountKey(keys, file)
            val key = dedicated ?: existingKey(keys, keyAlias) ?: throw AccountReadFailure(AccountReadStage.KEYSTORE)
            try {
                decrypt(key, aad, encoded)
            } catch (error: AEADBadTagException) {
                // v1 records no alias. If the dedicated alias was unavailable at write time,
                // the original installation key may still authenticate the same account file.
                if (dedicated == null) throw error
                val original = existingKey(keys, keyAlias) ?: throw error
                decrypt(original, aad, encoded)
            }
        } catch (_: AEADBadTagException) {
            throw AccountReadFailure(AccountReadStage.INTEGRITY)
        } catch (_: Exception) {
            throw AccountReadFailure(AccountReadStage.KEYSTORE)
        }
    }

    private fun decrypt(key: SecretKey, aad: ByteArray, encoded: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, encoded.copyOfRange(1, 13)))
        cipher.updateAAD(aad)
        // Bound individual Keystore calls on older TV ROMs. Keep the authentication tag
        // in the final chunk and never pass partial results to the account decoder.
        var offset = 13
        var partial: java.io.ByteArrayOutputStream? = null
        while (encoded.size - offset > KEYSTORE_CHUNK_BYTES + 16) {
            cipher.update(encoded, offset, KEYSTORE_CHUNK_BYTES)?.takeIf { it.isNotEmpty() }?.let { bytes ->
                if (partial == null) partial = java.io.ByteArrayOutputStream()
                partial?.write(bytes)
            }
            offset += KEYSTORE_CHUNK_BYTES
        }
        val last = cipher.doFinal(encoded, offset, encoded.size - offset)
        val verified = partial?.apply { write(last) }?.toByteArray() ?: last
        return String(verified, Charsets.UTF_8)
    }

    private fun write(file: AtomicFile, aad: ByteArray, maxBytes: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxBytes - 64) throw IOException("账号本机资料过大，请清理后重试")
        val encoded = try {
            val cipher = encryptionCipher(file)
            cipher.updateAAD(aad)
            byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(bytes)
        } catch (_: Exception) { throw IOException("无法加密保存账号资料") }
        var output: java.io.FileOutputStream? = null
        try {
            output = file.startWrite()
            output.write(encoded)
            output.fd.sync()
            file.finishWrite(output)
        } catch (_: Exception) {
            output?.let { file.failWrite(it) }
            throw IOException("账号资料保存失败，请检查本机剩余空间")
        }
    }

    override fun erase() = synchronized(LOCK) {
        // This is deliberately confined to the account snapshot. Guest LibraryStore is independent.
        file.delete()
        if (!missing(file) || !Files.notExists(File(file.baseFile.path + ".new").toPath())) {
            throw IOException("本机账号登录资料未能清除")
        }
        accountReadFailed = false
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private val separateAccountAlias get() = "$keyAlias.account"

    // AndroidKeyStore.containsAlias can also return false for a transient lookup error.
    // Fetch the key directly so an unavailable Keystore can trigger the normal startup retry.
    private fun accountKey(keys: KeyStore, target: AtomicFile): SecretKey? =
        if (target === file) existingKey(keys, separateAccountAlias) else null

    private fun existingKey(keys: KeyStore, alias: String): SecretKey? {
        val key = keys.getKey(alias, null)
        if (key is SecretKey) return key
        if (key != null || keys.containsAlias(alias)) throw UnrecoverableKeyException()
        return null
    }

    private fun encryptionCipher(target: AtomicFile): Cipher {
        val keys = keyStore()
        fun cipher(key: SecretKey) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        try {
            (accountKey(keys, target) ?: existingKey(keys, keyAlias))?.let { return cipher(it) }
        } catch (error: GeneralSecurityException) {
            // An invalidated key can still have a visible alias. Only a new account without
            // a snapshot may move to its own alias. Never replace the installation key.
            if (target !== file || !missing(file) || keys.containsAlias(separateAccountAlias)) throw error
            return cipher(createKey(separateAccountAlias))
        }
        if (!missing(target)) throw IOException("已有加密资料，无法创建新密钥")
        // Account and SMS registration historically share an alias. If the user explicitly
        // erased the account while the SMS key is missing, never replace that installation key.
        val alias = when {
            target === file && !missing(smsDeviceFile) -> separateAccountAlias
            target === smsDeviceFile && !missing(file) -> throw IOException("暂时无法读取本机账号密钥")
            else -> keyAlias
        }
        if (keys.containsAlias(alias)) throw IOException("本机账号密钥不可用")
        return cipher(createKey(alias))
    }

    private fun createKey(alias: String): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).setKeySize(256).build())
        }.generateKey()

    companion object {
        private const val KEY_ALIAS = "hongguo.personal.account.v1"
        private const val MAX_BYTES = 12 * 1024 * 1024
        private const val MAX_SMS_DEVICE_BYTES = 64 * 1024
        private const val KEYSTORE_CHUNK_BYTES = 16 * 1024
        private const val VERSION: Byte = 1
        private val AAD = "com.hongguo.android.account.v1".toByteArray(Charsets.US_ASCII)
        private val SMS_DEVICE_AAD = "com.hongguo.android.sms-device.v1".toByteArray(Charsets.US_ASCII)
        private val LOCK = Any()
    }
}

/** Pure codec shared by the encrypted store and persistence regression tests. */
internal object AccountDiskCodec {
    private fun number(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: 0
        else -> 0
    }.coerceAtLeast(0)
    private fun map(value: Any?): Map<String, Any?> = Json.optObj(value) ?: emptyMap()
    private fun list(value: Any?): List<Any?> = Json.optArr(value)
    private fun entry(value: com.hongguo.android.LibraryEntry) = Json.parse(LibraryCodec.encode(LibrarySnapshot(history = listOf(value))))
    private fun readEntry(value: Any?): com.hongguo.android.LibraryEntry? = LibraryCodec.decode(Json.stringify(value)).history.firstOrNull()
    private fun library(cache: AccountCache) = Json.parse(LibraryCodec.encode(LibrarySnapshot(cache.favorites, cache.history)))

    private fun websiteOnly(value: AccountCredentials?): AccountCredentials? = value?.also {
        if (it.source != AccountCredentialSource.WEBSITE) throw IOException("待验证的官网登录资料来源无效")
    }

    private fun decodeWebsiteCredentials(value: Any?): AccountCredentials? {
        if (value == null) return null
        if (value !is String) throw IOException("待验证的官网登录资料格式无效")
        // This optional field did not exist in old snapshots. Its new entries must have an explicit
        // website provenance; the general credential decoder's legacy default must not grant it.
        if (map(Json.parse(value))["source"] != AccountCredentialSource.WEBSITE.name)
            throw IOException("待验证的官网登录资料来源无效")
        return websiteOnly(AccountCredentials.fromJson(value))
    }

    fun encode(value: AccountDisk): String = Json.stringify(linkedMapOf(
        "version" to 1,
        "credentials" to value.credentials?.toJson(),
        "websiteCredentials" to websiteOnly(value.websiteCredentials)?.toJson(),
        "profile" to value.profile?.let { mapOf("id" to it.id, "nickname" to it.nickname, "avatar" to it.avatarUrl) },
        "websiteProfile" to value.websiteProfile?.takeIf { value.websiteCredentials != null }
            ?.let { mapOf("nickname" to it.nickname, "avatar" to it.avatarUrl) },
        "smsRetryAt" to value.smsRetryAt,
        "accounts" to value.accounts.mapValues { (_, cache) -> mapOf(
            "library" to library(cache),
            "favoriteFolders" to cache.favoriteFolders.map { folder ->
                mapOf("id" to folder.id, "name" to folder.name, "ids" to folder.seriesIds.toList(),
                    "partial" to folder.partial, "detailUnavailable" to folder.detailUnavailable)
            },
            "hiddenFavoriteIds" to cache.hiddenFavoriteIds.filter(::validContentId),
            "reservations" to Json.parse(LibraryCodec.encode(LibrarySnapshot(history = cache.reservations))),
            "online" to cache.reservationOnlineIds.toList(),
            "releaseTexts" to cache.reservationReleaseTexts,
            "likes" to Json.parse(LibraryCodec.encode(LibrarySnapshot(history = cache.likes))),
            "pending" to cache.pending.mapValues { (_, progress) -> mapOf("entry" to entry(progress.entry), "duration" to progress.durationMs, "revision" to progress.revision) },
            "attempts" to cache.favoriteAttempts.mapValues { (_, attempt) -> mapOf("add" to attempt.add, "at" to attempt.startedAt) },
            "pendingFollowing" to cache.pendingFollowing,
            "syncEnabled" to cache.syncEnabled, "lastSyncAt" to cache.lastSyncAt,
        ) },
    ))

    fun decode(value: String): AccountDisk {
        val root = map(Json.parse(value))
        if (number(root["version"]) != 1L) throw IOException("账号数据版本不支持")
        val profileRaw = map(root["profile"])
        val profile = (profileRaw["id"] as? String)?.takeIf(::validBusinessAccountId)?.let {
            CloudProfile(it, (profileRaw["nickname"] as? String).orEmpty().take(256),
                ProfileRules.safeImageUrl(profileRaw["avatar"]).orEmpty())
        }
        val credentials = (root["credentials"] as? String)?.let { AccountCredentials.fromJson(it) }
        if ((profile == null) != (credentials == null)) throw IOException("账号数据不完整")
        val websiteCredentials = decodeWebsiteCredentials(root["websiteCredentials"])
        val websiteProfile = map(root["websiteProfile"]).takeIf { websiteCredentials != null && it.isNotEmpty() }?.let {
            WebsiteProfile((it["nickname"] as? String)?.trim()?.take(64)?.ifEmpty { null }, ProfileRules.safeImageUrl(it["avatar"]))
        }
        val accounts = map(root["accounts"]).filterKeys(::validBusinessAccountId).mapValues { (_, raw) ->
            val cache = map(raw)
            val library = LibraryCodec.decode(Json.stringify(cache["library"]))
            val reservations = LibraryCodec.decode(Json.stringify(cache["reservations"])).history
            // Absent in data saved by versions before 0.7.14.
            val likes = cache["likes"]?.let { LibraryCodec.decode(Json.stringify(it)).history }.orEmpty()
            AccountCache(
                history = library.history, favorites = library.favorites, likes = likes, reservations = reservations,
                favoriteFolders = list(cache["favoriteFolders"]).take(500).mapNotNull { value ->
                    val folder = map(value)
                    val id = (folder["id"] as? String)?.takeIf(::validContentId) ?: return@mapNotNull null
                    val name = (folder["name"] as? String)?.trim()?.takeIf { it.length in 1..128 } ?: return@mapNotNull null
                    FavoriteFolder(id, name, list(folder["ids"]).filterIsInstance<String>().filter(::validContentId).toSet(),
                        partial = folder["partial"] == true, detailUnavailable = folder["detailUnavailable"] == true)
                }.distinctBy { it.id },
                hiddenFavoriteIds = list(cache["hiddenFavoriteIds"]).filterIsInstance<String>().filter(::validContentId).toSet(),
                reservationOnlineIds = list(cache["online"]).filterIsInstance<String>().filter(::validContentId).toSet(),
                // Absent in data saved by versions before 0.7.25.
                reservationReleaseTexts = map(cache["releaseTexts"]).entries.mapNotNull { (id, text) ->
                    (text as? String)?.trim()?.take(AccountRepository.RELEASE_TEXT_LIMIT)?.takeIf {
                        it.isNotEmpty() && validContentId(id.removePrefix("reservation:"))
                    }?.let { id to it }
                }.take(200).toMap(),
                pending = map(cache["pending"]).entries.mapNotNull { (id, item) ->
                    val pending = map(item)
                    readEntry(pending["entry"])?.takeIf { it.card.id == id && it.episodeId.isNotBlank() }?.let {
                        id to PendingProgress(it, number(pending["duration"]), number(pending["revision"]))
                    }
                }.take(200).toMap(),
                favoriteAttempts = map(cache["attempts"]).filterKeys(::validContentId).mapValues { (_, item) ->
                    val attempt = map(item)
                    FavoriteAttempt(attempt["add"] == true, number(attempt["at"]))
                },
                pendingFollowing = map(cache["pendingFollowing"]).mapNotNull { (id, target) ->
                    if (FollowingProtocol.supports(id) && target is Boolean) id to target else null
                }.toMap(),
                syncEnabled = cache["syncEnabled"] == true, lastSyncAt = number(cache["lastSyncAt"]),
            )
        }
        return AccountDisk(credentials, profile, accounts, number(root["smsRetryAt"]), websiteCredentials, websiteProfile)
    }
}

internal fun validContentId(value: String): Boolean = value.matches(Regex("[0-9]{1,30}")) && value.any { it != '0' }
