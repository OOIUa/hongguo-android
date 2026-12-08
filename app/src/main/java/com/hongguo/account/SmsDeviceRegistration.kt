package com.hongguo.account

import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.AccountVerificationStage
import com.hongguo.account.protocol.DeviceRegister
import com.hongguo.account.protocol.normalizeAppDeviceCookie
import com.hongguo.account.protocol.parseObject
import com.hongguo.account.protocol.str
import com.hongguo.account.protocol.validIdentifier
import com.hongguo.account.protocol.verifyAccountStage
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** One installation-owned device. A registration is usable only after the private write succeeds. */
internal class SmsDeviceRegistration(
    private val read: () -> String?,
    private val write: (String) -> Unit,
    private val register: () -> DeviceRegister.Registered?,
) {
    fun obtain(): DeviceRegister.Registered = verifyAccountStage(AccountVerificationStage.DEVICE) {
        synchronized(LOCK) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            val saved = try {
                read()?.let(::decode)
            } catch (_: Exception) {
                throw AccountProtocolException("无法读取本机短信设备资料")
            }
            if (saved != null) return@synchronized saved
            val device = register() ?: throw AccountProtocolException("本机短信设备注册失败，请稍后再试")
            // Use the same validated fields on the first attempt and after a relaunch.
            val encoded = encode(device)
            val prepared = decode(encoded)
            try {
                write(encoded)
            } catch (_: Exception) {
                throw AccountProtocolException("无法保存本机短信设备资料，请检查存储空间后重试")
            }
            prepared
        }
    }

    private fun encode(value: DeviceRegister.Registered): String = JSONObject()
        .put("deviceId", value.deviceId).put("installId", value.installId)
        .put("device", JSONObject(value.device))
        .put("cookies", normalizeAppDeviceCookie(value.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }))
        .toString()

    private fun decode(value: String): DeviceRegister.Registered {
        val json = parseObject(value)
        val deviceId = json.str("deviceId")
        val installId = json.str("installId")
        val fields = json.getJSONObject("device")
        val device = fields.keys().asSequence().associateWith { fields.getString(it) }
        if (!validIdentifier(deviceId) || !validIdentifier(installId) ||
            listOf("cdid", "openudid", "clientudid").any { device[it].isNullOrBlank() }) {
            throw AccountProtocolException("本机短信设备资料无效")
        }
        val cookies = normalizeAppDeviceCookie(json.str("cookies")).split(';').filter(String::isNotBlank)
            .associate { it.substringBefore('=').trim() to it.substringAfter('=') }
        return DeviceRegister.Registered(deviceId, installId, cookies = cookies, device = device)
    }

    private companion object {
        val LOCK = Any()
    }
}
