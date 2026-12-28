package com.hongguo.account

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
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

/** Observe only while the phone or TV UI is visible. A manual retry remains available on older TV ROMs. */
@Composable
internal fun AccountForegroundEffect(model: AccountViewModel, status: AccountSessionStatus) {
    LifecycleEventEffect(Lifecycle.Event.ON_START) { model.checkLocalReservations() }
    // Keep the same callback across retries. Re-registering on each failure would replay onAvailable.
    if (status != AccountSessionStatus.RESTORING && status != AccountSessionStatus.NEEDS_VERIFICATION) return
    LifecycleStartEffect(model) {
        val manager = model.getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var validated = false

            override fun onAvailable(network: Network) {
                validated = false
                model.onNetworkAvailable()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val ready = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (ready && !validated) model.onNetworkAvailable()
                validated = ready
            }
        }
        val registered = manager != null && runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        onStopOrDispose {
            if (registered) runCatching { manager?.unregisterNetworkCallback(callback) }
        }
    }
}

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
    internal fun onNetworkAvailable() = repository.onNetworkAvailable()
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
    fun recheckFavoriteRemoval(issue: FavoriteRemovalIssue) = repository.resolveFavorite(issue.seriesId, issue)
    fun hideFavoriteLocally(issue: FavoriteRemovalIssue) = repository.hideFavoriteLocally(issue)
    fun dismissFavoriteRemoval(issue: FavoriteRemovalIssue) = repository.dismissFavoriteRemoval(issue)
    fun reserve(work: RelatedWork, expectedOwner: String? = ownerKey) = repository.reserve(work, expectedOwner)
    fun cancelReservation(card: DramaCard, expectedOwner: String? = ownerKey, origin: ReservationOrigin = ReservationOrigin.DEFAULT) =
        repository.cancelReservation(card, expectedOwner, origin)
    fun selectSection(section: AccountSection) = repository.selectSection(section)
    fun consumeMessage() = repository.consumeMessage()
    fun consumeReservationResult(result: ReservationResult) = repository.consumeReservationResult(result)
    fun reportProgress(entry: LibraryEntry, durationMs: Long, force: Boolean = false, ownerKey: String? = this.ownerKey) =
        repository.reportProgress(entry, durationMs, force, ownerKey)
    fun flushProgress(ownerKey: String?) = repository.flushProgress(ownerKey, manual = true)
}
