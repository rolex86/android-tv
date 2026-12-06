package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamAutoPlaySource
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamAutoPlayContinuityTest {
    @Test fun `same manual provider wins before higher quality`() {
        val preferred = stream("Prehraj.to", "Series.S01E02.CZ.720p.mkv", "720p")
        val other = stream("Webshare", "Series.Other.S01E02.CZ.2160p.mkv", "2160p")
        assertEquals(listOf(preferred), best(listOf(other, preferred), "Prehraj.to", listOf("cs")))
    }

    @Test fun `czech flag style hint in stream name is also used by autoplay`() {
        val preferred = stream(
            addon = "Prehraj.to",
            filename = "Series.S01E02.1080p.mkv",
            name = "[CZ] Series 1080p",
            binge = "group",
        )
        val other = stream(
            addon = "Webshare",
            filename = "Series.Other.S01E02.EN.2160p.mkv",
            binge = "other",
        )
        val continuity = StreamAutoPlayContinuity(
            preferredProvider = "Prehraj.to",
            preferredLanguages = listOf("cs"),
            preferredBingeGroup = "group",
            currentFilename = "Series.S01E01.1080p.mkv",
            currentSeason = 1,
            currentEpisode = 1,
            nextSeason = 1,
            nextEpisode = 2,
        )
        assertEquals(
            listOf(preferred),
            StreamAutoPlayContinuityPolicy.bestCandidates(listOf(other, preferred), continuity),
        )
        assertEquals(
            setOf("cs"),
            StreamAutoPlayContinuityPolicy.languageEvidence(preferred).languages,
        )
    }

    @Test fun `required language wins before provider`() {
        val wrong = stream("Prehraj.to", "Series.S01E02.EN.1080p.mkv")
        val correct = stream("Webshare", "Series.S01E02.CZ.1080p.mkv")
        assertEquals(listOf(correct), best(listOf(wrong, correct), "Prehraj.to", listOf("cs")))
    }

    @Test fun `multilingual preferred provider stream remains eligible`() {
        val multilingual = stream("Prehraj.to", "Series.S01E02.CZ.EN.1080p.mkv")
        val other = stream("Webshare", "Series.S01E02.CZ.1080p.mkv")
        assertEquals(listOf(multilingual), best(listOf(other, multilingual), "Prehraj.to", listOf("cs")))
        assertEquals(setOf("cs", "en"), StreamAutoPlayContinuityPolicy.languageEvidence(multilingual).languages)
    }

    @Test fun `unknown language on preferred provider continues when release continuity is strong`() {
        val preferredUnknown = stream("Prehraj.to", "Series.S01E02.1080p.mkv", binge = "group")
        val otherConfirmed = stream("Webshare", "Series.Other.S01E02.CZ.2160p.mkv", binge = "other")
        val continuity = StreamAutoPlayContinuity(
            preferredProvider = "Prehraj.to",
            preferredLanguages = listOf("cs"),
            preferredBingeGroup = "group",
            currentFilename = "Series.S01E01.1080p.mkv",
            currentSeason = 1,
            currentEpisode = 1,
            nextSeason = 1,
            nextEpisode = 2,
        )
        assertEquals(
            listOf(preferredUnknown),
            StreamAutoPlayContinuityPolicy.bestCandidates(listOf(otherConfirmed, preferredUnknown), continuity),
        )
    }

    @Test fun `explicit wrong language on preferred provider is rejected`() {
        val preferredEnglish = stream("Prehraj.to", "Series.S01E02.EN.1080p.mkv", binge = "group")
        val otherCzech = stream("Webshare", "Series.Other.S01E02.CZ.1080p.mkv", binge = "other")
        val continuity = StreamAutoPlayContinuity(
            preferredProvider = "Prehraj.to",
            preferredLanguages = listOf("cs"),
            preferredBingeGroup = "group",
            currentFilename = "Series.S01E01.1080p.mkv",
            currentSeason = 1,
            currentEpisode = 1,
            nextSeason = 1,
            nextEpisode = 2,
        )
        assertEquals(
            listOf(otherCzech),
            StreamAutoPlayContinuityPolicy.bestCandidates(listOf(preferredEnglish, otherCzech), continuity),
        )
    }

    @Test fun `unknown only without strong continuity opens picker`() {
        val unknown = stream("Prehraj.to", "Unrelated.Release.1080p.mkv", binge = "other")
        assertTrue(best(listOf(unknown), "Prehraj.to", listOf("cs")).isEmpty())
    }

    @Test fun `secondary preferred language is used when primary unavailable`() {
        val english = stream("A", "Series.S01E02.EN.1080p.mkv")
        val german = stream("B", "Series.S01E02.DE.1080p.mkv")
        assertEquals(listOf(english), best(listOf(german, english), null, listOf("cs", "en")))
    }

    @Test fun `original language can be German`() {
        val german = stream("A", "Serie.S01E02.DE.1080p.mkv")
        val english = stream("B", "Serie.S01E02.EN.1080p.mkv")
        assertEquals(listOf(german), best(listOf(english, german), null, listOf("de")))
    }

    @Test fun `same release and binge wins inside provider`() {
        val same = stream("Webshare", "Example.Series.S01E02.CZ.1080p.mkv", binge = "group")
        val different = stream("Webshare", "Example.Series.Remux.S01E02.CZ.2160p.mkv", "2160p", "other")
        val continuity = StreamAutoPlayContinuity(
            preferredProvider = "Webshare",
            preferredLanguages = listOf("cs"),
            preferredBingeGroup = "group",
            currentFilename = "Example.Series.S01E01.CZ.1080p.mkv",
            currentSeason = 1, currentEpisode = 1, nextSeason = 1, nextEpisode = 2,
        )
        assertEquals(listOf(same), StreamAutoPlayContinuityPolicy.bestCandidates(listOf(different, same), continuity))
    }

    @Test fun `ranked regex quality cannot override continuity provider`() {
        val preferred = stream("Prehraj.to", "Series.S01E02.CZ.1080p.mkv", "1080p")
        val other = stream("Webshare", "Series.Other.S01E02.CZ.2160p.mkv", "2160p")
        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(other, preferred),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Prehraj.to", "Webshare"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            rankedRegexPatterns = listOf("2160p", "1080p"),
            continuity = StreamAutoPlayContinuity(
                preferredProvider = "Prehraj.to",
                preferredLanguages = listOf("cs"),
                currentFilename = "Series.S01E01.CZ.1080p.mkv",
                currentSeason = 1, currentEpisode = 1, nextSeason = 1, nextEpisode = 2,
            ),
        )
        assertEquals(preferred, selected)
    }

    @Test fun `Scooby Doo Czech MKV beats English MP4 regression`() {
        val english = stream("Webshare", "Scooby.Doo.S02E02.EN.1080p.mp4")
        val czech = stream("Prehraj.to", "Scooby.Doo.S02E02.CZ.1080p.mkv")
        assertEquals(listOf(czech), best(listOf(english, czech), "Prehraj.to", listOf("cs")))
    }

    private fun best(streams: List<Stream>, provider: String?, languages: List<String>) =
        StreamAutoPlayContinuityPolicy.bestCandidates(
            streams,
            StreamAutoPlayContinuity(
                preferredProvider = provider,
                preferredLanguages = languages,
                currentFilename = "Series.S01E01.CZ.1080p.mkv",
                currentSeason = 1, currentEpisode = 1, nextSeason = 1, nextEpisode = 2,
            )
        )

    private fun stream(
        addon: String,
        filename: String,
        name: String = filename,
        binge: String? = null,
    ): Stream = Stream(
        name = name,
        title = null,
        description = null,
        url = "https://example.com/" + addon.hashCode() + "/" + filename.hashCode(),
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = StreamBehaviorHints(
            notWebReady = null,
            bingeGroup = binge,
            countryWhitelist = null,
            proxyHeaders = null,
            filename = filename,
        ),
        addonName = addon,
        addonLogo = null,
    )
}
