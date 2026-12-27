// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.validIdentifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Serialized durable changes, with network calls outside the lock. The caller supplies an IO scope. */
internal class LocalReservationController(
    private val scope: CoroutineScope,
    private val storage: LocalReservationStorage,
    private val lookup: suspend (LocalReservation) -> LocalReservation,
    private val notifyRelease: (String, DramaCard) -> Boolean,
    private val dismiss: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val refreshLock = Mutex()
    private val mutable = MutableStateFlow(LocalReservationState())
    val state = mutable.asStateFlow()
    private val feedback = Channel<String>(Channel.BUFFERED)
    val messages = feedback.receiveAsFlow()

    private fun load(): Boolean {
        if (mutable.value.ready) return true
        return try {
            mutable.value = storage.read()
            true
        } catch (_: Exception) {
            mutable.value = LocalReservationState(error = "本机预约读取失败，请重新刷新")
            false
        }
    }

    private fun save(next: LocalReservationState): Boolean {
        return try {
            storage.write(next)
            mutable.value = next.copy(error = null)
            true
        } catch (_: Exception) {
            val message = "本机预约未能保存，请稍后重试"
            mutable.value = mutable.value.copy(error = message)
            feedback.trySend(message)
            false
        }
    }

    internal suspend fun entriesForBackup(): List<LocalReservation> = lock.withLock {
        check(load())
        mutable.value.entries
    }

    /** Keep device reminder settings and outstanding lookup identities. Restore is local only. */
    internal suspend fun restoreMissing(incoming: List<LocalReservation>): Int = lock.withLock {
        check(load())
        val current = mutable.value
        val entries = current.entries.addMissingFrom(incoming)
        if (entries != current.entries) check(save(current.copy(entries = entries)))
        entries.size - current.entries.size
    }

    fun reserve(record: LocalReservation, validSession: () -> Boolean) = scope.launch {
        lock.withLock {
            if (!load()) {
                feedback.trySend("本机预约读取失败，请稍后重试")
                return@launch
            }
            val current = mutable.value
            if (!validSession()) {
                feedback.trySend("账号已变化，请重新确认预约")
            } else if (!validIdentifier(record.id) || record.card.title.isBlank()) {
                feedback.trySend("暂无可预约的作品信息")
            } else if (current.entries.any { it.id == record.id || it.card.id == record.id || record.id in it.aliases }) {
                feedback.trySend("已在本机预约")
            } else if (save(current.copy(entries = listOf(record) + current.entries))) {
                feedback.trySend("已在本机预约，可在「我的预约」查看")
                // Capture the link to a playable series while its preview card is still listed.
                scope.launch { checkPending(manual = false, added = record) }
            }
        }
    }

    fun cancel(id: String, validSession: () -> Boolean) = scope.launch {
        lock.withLock {
            if (!load()) return@launch
            val current = mutable.value
            if (!validSession()) {
                feedback.trySend("账号已变化，请重新确认取消预约")
            } else if (current.entries.any { it.id == id } && save(current.copy(entries = current.entries.filterNot { it.id == id }))) {
                dismiss(current.entries.first { it.id == id }.card.id)
                feedback.trySend("已取消本机预约")
            }
        }
    }

    fun setReminders(enabled: Boolean) = scope.launch {
        lock.withLock {
            if (!load()) return@launch
            val current = mutable.value
            if (current.remindersEnabled == enabled) return@launch
            if (save(current.copy(remindersEnabled = enabled)) && !enabled) {
                current.entries.filter { it.online }.forEach { dismiss(it.card.id) }
            }
        }
    }

    fun refresh(manual: Boolean = false) = scope.launch {
        if (!refreshLock.isLocked) checkPending(manual)
    }

    private suspend fun checkPending(manual: Boolean, added: LocalReservation? = null) = refreshLock.withLock {
        val pending = lock.withLock {
            if (!load()) return
            val current = mutable.value
            val time = now()
            val candidates = current.entries.filter {
                !it.online && if (added != null) it === added else manual || it.due(time)
            }.sortedBy { it.checkedAt }
            if (candidates.isEmpty()) {
                if (manual) mutable.value = current.copy(error = null)
                return
            }
            mutable.value = current.copy(refreshing = true, error = null)
            if (manual) candidates else candidates.take(12)
        }
        var incomplete = false
        var notificationFailed = false
        try {
            for (pair in pending.chunked(2)) {
                val updates = coroutineScope {
                    pair.map { original -> async { checkOne(original) } }.map { it.await() }
                }
                lock.withLock {
                    val current = mutable.value
                    val entries = current.entries.toMutableList()
                    for ((original, update) in pair.zip(updates)) {
                        // Removing, or removing and re-adding, invalidates an outstanding lookup.
                        val index = entries.indexOfFirst { it === original }
                        if (index < 0) continue
                        val failed = update == null || update.checkFailed
                        if (failed) incomplete = true
                        entries[index] = (update ?: original).copy(checkedAt = now(), checkFailed = failed)
                    }
                    if (entries != current.entries) {
                        val merged = entries.mergeSeries()
                        // Persist before posting, so a restart never replays earlier releases.
                        if (!save(current.copy(entries = merged))) return
                        if (current.remindersEnabled) {
                            val previous = current.entries.filter { it.online }.mapTo(hashSetOf()) { it.card.id }
                            for (item in merged) {
                                if (item.online && item.card.id !in previous && !notifyRelease(item.card.id, item.card)) {
                                    notificationFailed = true
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            lock.withLock {
                val current = mutable.value
                mutable.value = current.copy(refreshing = false, error = current.error ?:
                    if (incomplete) "部分排期暂时无法更新，已保留本机预约" else null)
                if (notificationFailed) feedback.trySend("新剧已上线，请在系统设置中检查通知权限")
            }
        }
    }

    private suspend fun checkOne(item: LocalReservation): LocalReservation? = try {
        withTimeoutOrNull(20_000) { lookup(item.copy(checkFailed = false)) }?.takeIf { it.id == item.id && validIdentifier(it.card.id) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun LocalReservation.due(time: Long): Boolean {
        val interval = if (checkFailed) 5 * 60_000L else 4 * 60 * 60_000L
        return checkedAt <= 0 || time < checkedAt || time - checkedAt >= interval ||
            (publishAt > checkedAt && publishAt <= time)
    }
}
