package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

/** Never choose a software-only GL surface merely from a filename or codec label. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun rememberPlusAv1GlOutput(
    player: ExoPlayer,
    controller: PlayerRuntimeController,
    tunneling: Boolean
): Boolean {
    val enabled by controller.deviceLocalPlayerPreferences.plusAv1GlOutput.collectAsState(initial = false)
    if (!enabled) return false
    var activeDecoder by remember(player) {
        mutableStateOf(controller.formatsVideoDecoderName.takeIf { controller.plusVideoDecoderOwner === player })
    }
    var activeFormat by remember(player) { mutableStateOf(player.videoFormat) }
    DisposableEffect(player) {
        val listener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeDecoder = decoderName
                activeFormat = player.videoFormat ?: activeFormat
            }
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                activeFormat = format
            }
        }
        player.addAnalyticsListener(listener)
        onDispose { player.removeAnalyticsListener(listener) }
    }
    val format = activeFormat
    val color = format?.colorInfo
    if (controller.activeAssVideoEffect != null) return false
    return shouldUsePlusAv1GlOutput(
        enabled, tunneling, activeDecoder, format?.sampleMimeType,
        format?.width ?: -1, format?.height ?: -1, color?.colorTransfer,
        plusAv1BitDepth(color?.lumaBitdepth, format?.codecs, format?.initializationData.orEmpty()), color?.hdrStaticInfo != null
    )
}
