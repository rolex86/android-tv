package com.nuvio.tv.core.player

import com.nuvio.tv.core.streams.StreamAudioLanguageHint
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.PlayerSubtitleUtils
import com.nuvio.tv.ui.util.LANGUAGE_NAME_ALIASES
import com.nuvio.tv.ui.util.LANGUAGE_OVERRIDES
import java.util.Locale

data class StreamAutoPlayContinuity(
    val preferredProvider: String? = null,
    val preferredLanguages: List<String> = emptyList(),
    val preferredBingeGroup: String? = null,
    val currentFilename: String? = null,
    val currentSeason: Int? = null,
    val currentEpisode: Int? = null,
    val nextSeason: Int? = null,
    val nextEpisode: Int? = null,
)

data class StreamLanguageEvidence(
    val languages: Set<String>,
    val source: String,
) {
    val isKnown: Boolean get() = languages.isNotEmpty()
    val isMultilingual: Boolean get() = languages.size > 1
}

object StreamAutoPlayContinuityPolicy {
    fun bestCandidates(
        streams: List<Stream>,
        continuity: StreamAutoPlayContinuity,
    ): List<Stream> {
        if (streams.isEmpty()) return streams

        var candidates = streams
        val preferredLanguages = continuity.preferredLanguages
            .map(::normalizeLanguage)
            .filter { it.isNotBlank() && it !in UNKNOWN_LANGUAGE_CODES }
            .distinct()

        val provider = continuity.preferredProvider?.trim()?.takeIf { it.isNotEmpty() }

        if (preferredLanguages.isNotEmpty()) {
            val evidence = candidates.associateWith(::languageEvidence)

            // Known mismatches are hard rejects. Unknown language is not a mismatch by itself.
            candidates = candidates.filter { stream ->
                val streamEvidence = evidence.getValue(stream)
                !streamEvidence.isKnown ||
                    languageRank(streamEvidence, preferredLanguages) < NO_LANGUAGE_MATCH
            }
            if (candidates.isEmpty()) return emptyList()

            // A manually preferred provider with strong episode/release continuity is allowed to
            // continue even when the next stream has no reliable language metadata. This is the
            // normal case for providers that omit audio-language hints between episodes.
            val preferredContinuityCandidates = provider?.let { preferred ->
                candidates.filter { stream ->
                    stream.addonName.equals(preferred, ignoreCase = true) &&
                        releaseRank(stream, continuity) <= STRONG_RELEASE_CONTINUITY_RANK
                }
            }.orEmpty()
            if (preferredContinuityCandidates.isNotEmpty()) {
                candidates = preferredContinuityCandidates
            } else {
                // Otherwise prefer confirmed requested language over unknown language.
                val bestLanguageRank = candidates.minOfOrNull { stream ->
                    languageRank(evidence.getValue(stream), preferredLanguages)
                }?.takeIf { it < NO_LANGUAGE_MATCH }

                if (bestLanguageRank != null) {
                    candidates = candidates.filter { stream ->
                        languageRank(evidence.getValue(stream), preferredLanguages) == bestLanguageRank
                    }
                } else {
                    // Unknown-only candidates without strong provider/release continuity are
                    // intentionally left unresolved so the caller can show the picker.
                    return emptyList()
                }
            }
        }

        if (provider != null) {
            val preferredProviderStreams = candidates.filter {
                it.addonName.equals(provider, ignoreCase = true)
            }
            if (preferredProviderStreams.isNotEmpty()) {
                candidates = preferredProviderStreams
            }
        }

        if (candidates.size <= 1) return candidates

        val bestReleaseRank = candidates.minOf { releaseRank(it, continuity) }
        return candidates.filter { releaseRank(it, continuity) == bestReleaseRank }
    }

    fun languageEvidence(stream: Stream): StreamLanguageEvidence {
        val structured = stream.clientResolve?.stream?.raw?.parsed?.languages.orEmpty()
            .map(::normalizeLanguage)
            .filter { it.isNotBlank() && it !in UNKNOWN_LANGUAGE_CODES }
            .toSet()
        if (structured.isNotEmpty()) {
            return StreamLanguageEvidence(structured, "parsed.languages")
        }

        val raw = stream.clientResolve?.stream?.raw
        val fileHints = listOfNotNull(
            raw?.filename,
            stream.clientResolve?.filename,
            stream.behaviorHints?.filename,
            stream.debridCacheStatus?.cachedName,
            raw?.torrentName,
            stream.clientResolve?.torrentName,
            raw?.parsed?.rawTitle,
        )
        val fromFiles = fileHints.asSequence()
            .flatMap { detectLanguagesInReleaseText(it).asSequence() }
            .toSet()
        if (fromFiles.isNotEmpty()) {
            return StreamLanguageEvidence(fromFiles, "filename")
        }

        if (StreamAudioLanguageHint.isLikelyCzechAudio(stream)) {
            return StreamLanguageEvidence(setOf("cs"), "shared-czech-audio-hint")
        }

        val explicitAudioText = listOfNotNull(stream.name, stream.title, stream.description)
            .filter(::containsAudioQualifier)
        val fromExplicitAudio = explicitAudioText.asSequence()
            .flatMap { detectLanguagesInReleaseText(it).asSequence() }
            .toSet()
        return if (fromExplicitAudio.isNotEmpty()) {
            StreamLanguageEvidence(fromExplicitAudio, "explicit-audio-text")
        } else {
            StreamLanguageEvidence(emptySet(), "unknown")
        }
    }

    fun describe(stream: Stream): String {
        val evidence = languageEvidence(stream)
        val languages = evidence.languages.sorted().joinToString(",").ifBlank { "unknown" }
        return "languages=$languages confidence=" +
            (if (evidence.isKnown) "confirmed" else "unknown") +
            " source=" + evidence.source
    }

    private fun languageRank(
        evidence: StreamLanguageEvidence,
        preferredLanguages: List<String>,
    ): Int {
        if (!evidence.isKnown) return NO_LANGUAGE_MATCH
        preferredLanguages.forEachIndexed { index, language ->
            if (evidence.languages.any { PlayerSubtitleUtils.matchesLanguageCode(it, language) }) {
                return index
            }
        }
        return NO_LANGUAGE_MATCH
    }

    private fun releaseRank(stream: Stream, continuity: StreamAutoPlayContinuity): Int {
        val filename = stream.behaviorHints?.filename
            ?: stream.clientResolve?.filename
            ?: stream.clientResolve?.stream?.raw?.filename
        val expected = continuity.currentFilename?.takeIf { it.isNotBlank() }?.let { current ->
            val currentEpisode = continuity.currentEpisode ?: return@let null
            val nextEpisode = continuity.nextEpisode ?: return@let null
            FilenameEpisodeMatcher.buildNextFilename(
                filename = current,
                currentSeason = continuity.currentSeason,
                currentEpisode = currentEpisode,
                nextSeason = continuity.nextSeason,
                nextEpisode = nextEpisode,
            )
        }
        val exact = FilenameEpisodeMatcher.matches(filename, expected)
        val family = if (
            !continuity.currentFilename.isNullOrBlank() &&
            continuity.currentEpisode != null &&
            continuity.nextEpisode != null
        ) {
            FilenameEpisodeMatcher.matchesNextRelease(
                currentFilename = continuity.currentFilename,
                candidateFilename = filename,
                currentSeason = continuity.currentSeason,
                currentEpisode = continuity.currentEpisode,
                nextSeason = continuity.nextSeason,
                nextEpisode = continuity.nextEpisode,
            )
        } else false
        val binge = !continuity.preferredBingeGroup.isNullOrBlank() &&
            stream.behaviorHints?.bingeGroup == continuity.preferredBingeGroup

        return when {
            binge && (exact || family) -> 0
            exact -> 1
            family -> 2
            binge -> 3
            else -> 4
        }
    }

    private fun detectLanguagesInReleaseText(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        val withoutSubtitleMarkers = stripSubtitleOnlyMarkers(text)
        val normalizedText = " " + withoutSubtitleMarkers
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim() + " "

        val result = linkedSetOf<String>()
        TEXT_LANGUAGE_ALIASES.forEach { (alias, language) ->
            if (normalizedText.contains(" $alias ")) result += language
        }

        UPPERCASE_TWO_LETTER.findAll(withoutSubtitleMarkers).forEach { match ->
            val normalized = normalizeLanguage(match.groupValues[1])
            if (normalized in KNOWN_LANGUAGE_CODES) result += normalized
        }
        return result
    }

    private fun stripSubtitleOnlyMarkers(text: String): String =
        SUBTITLE_BEFORE_LANGUAGE.replace(SUBTITLE_AFTER_LANGUAGE.replace(text, " "), " ")

    private fun containsAudioQualifier(text: String): Boolean =
        AUDIO_QUALIFIER.containsMatchIn(text)

    private fun normalizeLanguage(value: String): String =
        PlayerSubtitleUtils.normalizeLanguageCode(value).lowercase(Locale.ROOT)

    private val KNOWN_LANGUAGE_CODES by lazy {
        (
            Locale.getISOLanguages().map(::normalizeLanguage) +
                LANGUAGE_OVERRIDES.values.map(::normalizeLanguage) +
                LANGUAGE_NAME_ALIASES.values.map(::normalizeLanguage)
            )
            .filter { it.isNotBlank() && it !in UNKNOWN_LANGUAGE_CODES }
            .toSet()
    }

    private val TEXT_LANGUAGE_ALIASES by lazy {
        val aliases = linkedMapOf<String, String>()
        LANGUAGE_NAME_ALIASES.forEach { (name, code) ->
            aliases[tokenizeAlias(name)] = normalizeLanguage(code)
        }
        LANGUAGE_OVERRIDES.forEach { (alias, code) ->
            val token = tokenizeAlias(alias)
            if (token.length >= 3) aliases[token] = normalizeLanguage(code)
        }
        aliases.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .sortedByDescending { it.key.length }
            .associate { it.key to it.value }
    }

    private fun tokenizeAlias(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private val UPPERCASE_TWO_LETTER = Regex("""(?<![\p{L}\p{N}])([A-Z]{2})(?![\p{L}\p{N}])""")
    private val AUDIO_QUALIFIER = Regex(
        """(?iu)(?<![\p{L}\p{N}])(?:audio|dub|dubbed|dubbing|dabing|zvuk|voice)(?![\p{L}\p{N}])"""
    )
    private val SUBTITLE_AFTER_LANGUAGE = Regex(
        """(?iu)(?<![\p{L}\p{N}])[\p{L}]{2,20}[\s._/+:()\-]{0,12}(?:sub(?:s|title|titles)?|tit|titulky|srt|vtt)(?![\p{L}\p{N}])"""
    )
    private val SUBTITLE_BEFORE_LANGUAGE = Regex(
        """(?iu)(?<![\p{L}\p{N}])(?:sub(?:s|title|titles)?|tit|titulky|srt|vtt)[\s._/+:()\-]{1,12}[\p{L}]{2,20}(?![\p{L}\p{N}])"""
    )
    private val UNKNOWN_LANGUAGE_CODES = setOf("und", "unknown", "unk", "none")
    private const val STRONG_RELEASE_CONTINUITY_RANK = 3
    private const val NO_LANGUAGE_MATCH = 10_000
}
