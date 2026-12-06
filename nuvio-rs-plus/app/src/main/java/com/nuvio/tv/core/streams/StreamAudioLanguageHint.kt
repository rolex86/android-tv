package com.nuvio.tv.core.streams

import com.nuvio.tv.domain.model.Stream
import java.util.Locale

/**
 * Shared, metadata-only language hints used by both stream UI badges and autoplay.
 * No probing, network access or player initialization.
 */
object StreamAudioLanguageHint {
    private const val MAX_TEXT_LENGTH = 640

    private val czechReleaseMarker = Regex(
        """(?<![\p{L}\p{N}])(?:cz(?:[./_+-]sk)?|czsk|cze|ces|czech|cesky|česky|cestina|čeština)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )
    private val subtitleAfterLanguage = Regex(
        """(?<![\p{L}\p{N}])(?:cz(?:[./_+-]sk)?|czsk|cs|cze|ces|czech|cesky|česky|cestina|čeština)[\s._/+:()\-]{0,12}(?:sub(?:s|title|titles)?|tit|titulky|srt|vtt)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )
    private val subtitleBeforeLanguage = Regex(
        """(?<![\p{L}\p{N}])(?:sub(?:s|title|titles)?|tit|titulky|srt|vtt)(?:[\s._/+:()\-]{1,8}in)?[\s._/+:()\-]{1,12}(?:cz(?:[./_+-]sk)?|czsk|cs|cze|ces|czech|cesky|česky|cestina|čeština)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )
    private val explicitCzechAudio = Regex(
        """(?<![\p{L}\p{N}])(?:cz(?:[./_+-]sk)?|czsk|cs|cze|ces|czech|cesky|česky|český|cestina|čeština)[\s._/+:()\-]{0,14}(?:audio|dabing|dubbing|dubbed|dub|zvuk)(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])(?:audio|dabing|dubbing|dubbed|dub|zvuk)[\s._/+:()\-]{1,14}(?:cz(?:[./_+-]sk)?|czsk|cs|cze|ces|czech|cesky|česky|český|cestina|čeština)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )

    fun isLikelyCzechAudio(stream: Stream): Boolean {
        val resolve = stream.clientResolve
        val raw = resolve?.stream?.raw
        val candidates = listOfNotNull(
            raw?.filename,
            resolve?.filename,
            stream.behaviorHints?.filename,
            stream.debridCacheStatus?.cachedName,
            raw?.torrentName,
            resolve?.torrentName,
            raw?.parsed?.rawTitle,
            stream.name,
            stream.title,
            stream.description
        )
        return isLikelyCzechAudio(raw?.parsed?.languages, candidates)
    }

    fun isLikelyCzechAudio(parsedLanguages: List<String>?, candidates: List<String>): Boolean {
        val names = candidates.asSequence()
            .filter { it.isNotBlank() }
            .take(12)
            .map { it.take(MAX_TEXT_LENGTH) }
            .toList()
        val withoutSubtitleTags = names.map(::stripCzechSubtitleMarkers)

        if (withoutSubtitleTags.any(explicitCzechAudio::containsMatchIn)) return true

        val subtitleOnlyMention = names.indices.any { names[it] != withoutSubtitleTags[it] }
        val structuredCzech = parsedLanguages.orEmpty().any(::isCzechLanguage)
        if (structuredCzech && !subtitleOnlyMention) return true

        return withoutSubtitleTags.any(czechReleaseMarker::containsMatchIn)
    }

    private fun stripCzechSubtitleMarkers(text: String): String =
        subtitleBeforeLanguage.replace(subtitleAfterLanguage.replace(text, " "), " ")

    private fun isCzechLanguage(language: String): Boolean {
        val value = language.trim().lowercase(Locale.ROOT).replace('_', '-')
        return value == "cs" || value == "cs-cz" || value == "cz" ||
            value == "cze" || value == "ces" || value == "czech" ||
            value == "cesky" || value == "česky" || value == "čeština" ||
            value == "cestina" || value == "cz/sk" || value == "czsk"
    }
}
