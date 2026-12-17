package com.hongguo.account

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hongguo.android.LocalReservation
import com.hongguo.android.LocalReservationController
import com.hongguo.android.toCard
import com.hongguo.android.withDeviceReservations
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.ReservationOrigin
import com.hongguo.android.DramaCard
import com.hongguo.android.HongguoApplication
import com.hongguo.android.LibraryEntry

/** UI recreation does not create a new login session or resend a verification code. */
class AccountViewModel internal constructor(
    application: Application,
    private val local: LocalReservationController,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, (application as HongguoApplication).localReservations)

    private val repository = (application as HongguoApplication).accountRepository
    val state = repository.state
    val ownerKey: String? get() = repository.ownerKey
    val sessionKey: String get() = repository.sessionKey
    internal val localState = local.state
    internal val localMessages = local.messages
    internal val reservationState = combine(state, localState) { account, device ->
        account.withDeviceReservations(device.entries)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, state.value.withDeviceReservations(localState.value.entries))

    internal fun reserveLocal(work: RelatedWork, expectedSession: String) {
        if (!work.upcoming) return
        local.reserve(LocalReservation(work.series.id, work.toCard(), work.releaseText)) {
            expectedSession == sessionKey && ownerKey == null
        }
    }

    internal fun cancelLocalReservation(id: String, expectedSession: String) {
        local.cancel(id) { expectedSession == sessionKey }
    }

    internal fun checkLocalReservations() { local.refresh() }
    internal fun refreshLocalReservations() { local.refresh(manual = true) }
    internal fun setReservationReminders(enabled: Boolean) { local.setReminders(enabled) }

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
