// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import java.io.Closeable

internal interface CastTransport {
    suspend fun discover(onDevice: (DlnaDevice) -> Unit)
    suspend fun load(device: DlnaDevice, url: String, title: String, mimeType: String)
    suspend fun play(device: DlnaDevice)
    suspend fun pause(device: DlnaDevice)
    suspend fun stop(device: DlnaDevice)
    suspend fun seek(device: DlnaDevice, positionMs: Long)
    suspend fun status(device: DlnaDevice): DlnaStatus
}

internal interface CastSource : Closeable {
    val url: String
    val mimeType: String
}
