package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.streams.StreamAudioLanguageHint
import com.nuvio.tv.domain.model.Stream

/**
 * Fast, best-effort CZ-audio hint for the manual stream picker.
 *
 * Kept as the UI-facing wrapper so existing callers/tests stay stable, while the actual
 * detection is shared with autoplay.
 */
internal object CzechStreamAudioHint {
    fun isLikelyCzechAudio(stream: Stream): Boolean =
        StreamAudioLanguageHint.isLikelyCzechAudio(stream)

    internal fun fromHints(parsedLanguages: List<String>?, candidates: List<String>): Boolean =
        StreamAudioLanguageHint.isLikelyCzechAudio(parsedLanguages, candidates)
}
