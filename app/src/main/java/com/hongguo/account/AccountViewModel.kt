package com.hongguo.account

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.ReservationOrigin
import com.hongguo.android.DramaCard
import com.hongguo.android.HongguoApplication
import com.hongguo.android.LibraryEntry

/** UI recreation does not create a new login session or resend a verification code. */
class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as HongguoApplication).accountRepository
    val state = repository.state
    val ownerKey: String? get() = repository.ownerKey
    val sessionKey: String get() = repository.sessionKey
    fun startQrLogin() = repository.startQrLogin()
    fun cancelLogin() = repository.cancelLogin()
    fun sendSms(phone: String) = repository.sendSms(phone)
    fun verifySms(code: String) = repository.verifySms(code)
    fun retryWebsiteAccount() = repository.retryWebsiteAccount()
    fun logout() = repository.logout()
    fun refresh() = repository.refresh()
    fun setSyncEnabled(enabled: Boolean) = repository.setSyncEnabled(enabled)
    fun setFavorite(card: DramaCard, add: Boolean, expectedOwner: String? = ownerKey) = repository.setFavorite(card, add, expectedOwner)
    fun resolveFavorite(seriesId: String) = repository.resolveFavorite(seriesId)
    fun reserve(work: RelatedWork, expectedOwner: String? = ownerKey) = repository.reserve(work, expectedOwner)
    fun cancelReservation(card: DramaCard, expectedOwner: String? = ownerKey, origin: ReservationOrigin = ReservationOrigin.DEFAULT) =
        repository.cancelReservation(card, expectedOwner, origin)
    fun selectSection(section: AccountSection) = repository.selectSection(section)
    fun consumeMessage() = repository.consumeMessage()
    fun consumeReservationResult(result: ReservationResult) = repository.consumeReservationResult(result)
    fun reportProgress(entry: LibraryEntry, durationMs: Long, force: Boolean = false, ownerKey: String? = this.ownerKey) =
        repository.reportProgress(entry, durationMs, force, ownerKey)
    fun flushProgress(ownerKey: String?) = repository.flushProgress(ownerKey)
}
