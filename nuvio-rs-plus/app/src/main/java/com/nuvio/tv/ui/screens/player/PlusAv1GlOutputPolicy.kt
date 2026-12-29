package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.nuvio.tv.core.player.dvmkv.Av1BitDepthProbe

internal fun plusAv1BitDepth(lumaBitDepth: Int?, codecs: String?, initializationData: List<ByteArray> = emptyList()): Int? {
    if (lumaBitDepth != null && lumaBitDepth > 0) return lumaBitDepth
    val headerDepth = Av1BitDepthProbe.fromInitializationData(initializationData)
    if (headerDepth > 0) return headerDepth
    val token = codecs?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith("av01.", ignoreCase = true) }
    return token?.split('.')?.getOrNull(3)?.toIntOrNull()?.takeIf { it == 8 || it == 10 || it == 12 }
}

internal fun shouldUsePlusAv1GlOutput(
    enabled: Boolean,
    tunneling: Boolean,
    decoder: String?,
    mimeType: String?,
    width: Int,
    height: Int,
    colorTransfer: Int?,
    bitDepth: Int?,
    hasHdrMetadata: Boolean
): Boolean =
    enabled && !tunneling && !hasHdrMetadata &&
        decoder.equals("libdav1d", ignoreCase = true) &&
        mimeType == MimeTypes.VIDEO_AV1 &&
        width in 1..1920 && height in 1..1080 &&
        colorTransfer == C.COLOR_TRANSFER_SDR && bitDepth == 8
