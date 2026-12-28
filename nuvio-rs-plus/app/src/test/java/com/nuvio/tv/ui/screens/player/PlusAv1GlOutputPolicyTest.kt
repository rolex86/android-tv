package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.*
import org.junit.Test

class PlusAv1GlOutputPolicyTest {
    private fun eligible(
        enabled: Boolean = true,
        tunnel: Boolean = false,
        decoder: String? = "libdav1d",
        mime: String? = MimeTypes.VIDEO_AV1,
        width: Int = 1920,
        height: Int = 1080,
        transfer: Int? = C.COLOR_TRANSFER_SDR,
        depth: Int? = 8,
        hdr: Boolean = false
    ) = shouldUsePlusAv1GlOutput(enabled, tunnel, decoder, mime, width, height, transfer, depth, hdr)

    @Test fun restrictGlToConfirmedEightBitSdrDav1d() {
        assertTrue(eligible())
        assertFalse(eligible(enabled = false))
        assertFalse(eligible(decoder = null))
        assertFalse(eligible(decoder = "c2.android.av1.decoder"))
        assertFalse(eligible(decoder = "c2.vendor.av1.decoder"))
        assertFalse(eligible(mime = MimeTypes.VIDEO_H265))
        assertFalse(eligible(mime = MimeTypes.VIDEO_H264))
        assertFalse(eligible(mime = MimeTypes.VIDEO_DOLBY_VISION))
        assertFalse(eligible(tunnel = true))
        assertFalse(eligible(width = 3840, height = 2160))
        assertFalse(eligible(width = -1))
        assertFalse(eligible(transfer = null))
        assertFalse(eligible(transfer = C.COLOR_TRANSFER_ST2084))
        assertFalse(eligible(transfer = C.COLOR_TRANSFER_HLG))
        assertFalse(eligible(hdr = true))
        assertFalse(eligible(depth = null))
        assertFalse(eligible(depth = 10))
        assertFalse(eligible(depth = 12))
    }

    @Test fun bitDepthUsesKnownMetadataOrAv1CodecString() {
        assertEquals(8, plusAv1BitDepth(null, "av01.0.08M.08"))
        assertEquals(10, plusAv1BitDepth(-1, "av01.0.08M.10"))
        assertEquals(10, plusAv1BitDepth(10, "av01.0.08M.08"))
        assertNull(plusAv1BitDepth(null, "av1"))
        assertNull(plusAv1BitDepth(null, null))
    }
}
