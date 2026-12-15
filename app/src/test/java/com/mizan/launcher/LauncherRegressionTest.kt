package com.mizan.launcher

import com.mizan.launcher.core.AppSearch
import com.mizan.launcher.core.Artwork
import com.mizan.launcher.core.IptvEpg
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.IptvLocks
import com.mizan.launcher.core.IptvStream
import com.mizan.launcher.core.JsonMini
import com.mizan.launcher.core.RedditRss
import com.mizan.launcher.core.RedditWallpapers
import com.mizan.launcher.core.Folder
import com.mizan.launcher.core.LayoutCodec
import com.mizan.launcher.core.LayoutData
import com.mizan.launcher.core.ProfileNames
import com.mizan.launcher.core.RedditCacheCodec
import com.mizan.launcher.core.RedditImage
import com.mizan.launcher.core.RemoteHttp
import com.mizan.launcher.core.RemoteProtocol
import com.mizan.launcher.data.DecodeBounds
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.util.Locale

class LauncherRegressionTest {
    private fun apps(vararg labels: String) = labels.mapIndexed { i, label -> AppSearch.Item("app.$i", label) }
    private fun search(query: String, vararg labels: String) = AppSearch.filter(apps(*labels), query).map { it.label }

    @Test fun searchRanksExactPrefixAndContains() {
        assertEquals(listOf("You", "YouTube", "My YouTube"), search("you", "My YouTube", "YouTube", "You"))
    }
    @Test fun searchSupportsAccentsAndSeparateWords() {
        assertEquals(listOf("Café TV"), search("tv cafe", "Café TV", "Café Radio"))
        assertEquals(listOf("Café TV"), search("cafe", "Café TV"))
    }
    @Test fun searchKeepsStableOrderWithinEachRank() {
        assertEquals(listOf("YouTube", "YouCount", "My YouTube"), search("you", "My YouTube", "YouTube", "YouCount"))
        val input = apps("Z", "A")
        assertSame(input, AppSearch.filter(input, "  "))
    }
    @Test fun searchDoesNotDependOnTurkishDeviceCasing() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(listOf("IPTV"), search("iptv", "IPTV"))
        } finally { Locale.setDefault(old) }
    }
    @Test fun jsonRejectsNonJsonNumbers() {
        for (bad in listOf("01", "+1", ".5", "1.", "1e", "1e9999", "--2", "[01]")) {
            assertNull(bad, JsonMini.parse(bad))
        }
    }
    @Test fun jsonAcceptsValidNumbersAndEscapedUnicode() {
        assertEquals(-1250.0, JsonMini.parse("-1.25e+3"))
        assertEquals("café", JsonMini.parse("\"caf\\u00e9\""))
    }
    @Test fun jsonRejectsRawControlsTrailingGarbageAndDeepNesting() {
        assertNull(JsonMini.parse("\"a\nb\""))
        assertNull(JsonMini.parse("{} trailing"))
        assertNull(JsonMini.parse("[".repeat(5000) + "0" + "]".repeat(5000)))
        assertNull(JsonMini.parse("{\"a\":1,}"))
    }
    private fun request(body: ByteArray, extra: String = "", path: String = "/v1/command"): ByteArray =
        "POST $path HTTP/1.1\r\nContent-Length: ${body.size}\r\n$extra\r\n".toByteArray() + body
    private fun read(bytes: ByteArray) = RemoteHttp.readBody(ByteArrayInputStream(bytes))
    private fun rejects(status: Int, bytes: ByteArray) {
        try { read(bytes); fail("Request must be rejected") }
        catch (e: RemoteHttp.Invalid) { assertEquals(status, e.status) }
    }
    @Test fun remoteHttpCountsUtf8Bytes() {
        val body = "{\"title\":\"Café 📺\"}"
        assertEquals(body, read(request(body.toByteArray(Charsets.UTF_8))))
    }
    @Test fun remoteHttpReadsBodiesDeliveredInShortChunks() {
        val body = "{\"command\":\"status\"}"
        val input = object : ByteArrayInputStream(request(body.toByteArray())) {
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                super.read(bytes, offset, minOf(1, length))
        }
        assertEquals(body, RemoteHttp.readBody(input))
    }
    @Test fun remoteHttpRequiresExactRoute() {
        rejects(404, request("{}".toByteArray(), path = "/v1/command-extra"))
    }
    @Test fun remoteHttpRejectsOversizedAndTruncatedBodies() {
        rejects(413, request(ByteArray(8193)))
        rejects(400, "POST /v1/command HTTP/1.1\r\nContent-Length: 5\r\n\r\n{}".toByteArray())
    }
    @Test fun remoteHttpRejectsDuplicateLengthsAndTransferEncoding() {
        rejects(400, request("{}".toByteArray(), "Content-Length: 2\r\n"))
        rejects(400, request("{}".toByteArray(), "Transfer-Encoding: chunked\r\n"))
    }
    @Test fun remoteHttpRejectsBadUtf8AndMissingLength() {
        rejects(400, request(byteArrayOf(0xC3.toByte(), 0x28)))
        rejects(411, "POST /v1/command HTTP/1.1\r\n\r\n".toByteArray())
    }
    @Test fun remoteHttpBoundsHeadersAndAcceptsBodyAtLimit() {
        rejects(431, request("{}".toByteArray(), "X-Long: ${"x".repeat(8192)}\r\n"))
        assertEquals(8192, read(request(ByteArray(8192) { 65 })).length)
    }
    @Test fun samplingCapsPanoramasAndCeilingRounding() {
        assertEquals(64, DecodeBounds.sampleSize(32000, 16, 512))
        assertEquals(2, DecodeBounds.sampleSize(1025, 1, 1024))
        assertEquals(1, DecodeBounds.sampleSize(128, 128, 512))
        assertEquals(1 shl 22, DecodeBounds.sampleSize(Int.MAX_VALUE, 1, 512))
    }
    @Test fun pairingCodesUseAsciiDecimalDigits() {
        assertTrue(RemoteProtocol.isValidPairingCode("123456"))
        assertFalse(RemoteProtocol.isValidPairingCode("١٢٣٤٥٦"))
        assertFalse(RemoteProtocol.isValidPairingCode("12345"))
    }
    @Test fun appLockSwitchControlsAllMembershipCombinations() {
        assertTrue(RemoteProtocol.appRequiresPrompt(true, true))
        assertFalse(RemoteProtocol.appRequiresPrompt(true, false))
        assertFalse(RemoteProtocol.appRequiresPrompt(false, true))
        assertFalse(RemoteProtocol.appRequiresPrompt(false, false))
    }
    @Test fun categoryStampRejectsFutureStamps() {
        val now = 1_000_000L
        assertTrue(IptvLocks.stampValid(now - 60_000L, 5, now, 0L))
        // Exactly at expiry the gate prompts again (UnlockGrace rule).
        assertFalse(IptvLocks.stampValid(now - 5 * 60_000L, 5, now, 0L))
        // A stamp from the future (clock moved backwards) never grants grace.
        assertFalse(IptvLocks.stampValid(now + 60_000L, 5, now, 0L))
        assertFalse(IptvLocks.stampValid(now + 86_400_000L, 30, now, 0L))
        // Session mode ("every time") is unchanged: in-session stamps hold.
        assertTrue(IptvLocks.stampValid(now - 1_000L, 0, now, now - 5_000L))
        assertFalse(IptvLocks.stampValid(now - 10_000L, 0, now, now - 5_000L))
        // And through the shared visibility decision.
        assertTrue(IptvLocks.isLocked("xtream:vod:1", "Movies", setOf("xtream:vod:1"),
            mapOf("xtream:vod:1" to now + 60_000L), 5, now, 0L, true))
    }
    @Test fun xmlNumericRefsDecodeAstralAndRejectInvalid() {
        assertEquals("\uD83D\uDE00", IptvEpg.xmlUnescape("&#128512;"))
        assertEquals("\uD83D\uDE00", IptvEpg.xmlUnescape("&#x1F600;"))
        assertEquals("café", IptvEpg.xmlUnescape("caf&#233;"))
        // Out-of-range and surrogate references stay literal, never garbage chars.
        assertEquals("&#x110000;", IptvEpg.xmlUnescape("&#x110000;"))
        assertEquals("&#xD800;", IptvEpg.xmlUnescape("&#xD800;"))
        assertEquals("\uD83D\uDE00", RedditRss.xmlUnescape("&#128512;"))
    }
    @Test fun streamingNumbersMatchJsonMiniGrammar() {
        fun bad(json: String) {
            try { IptvStream.streamArray(StringReader(json)) {}; fail("must reject: $json") }
            catch (e: IllegalArgumentException) { }
        }
        bad("[{\"a\":01}]")
        bad("[{\"a\":+1}]")
        bad("[{\"a\":1.}]")
        bad("[{\"a\":.5}]")
        bad("[{\"a\":1e9999}]")
        bad("[{\"a\":--2}]")
        val rows = mutableListOf<Map<String, Any?>>()
        assertEquals(1, IptvStream.streamArray(StringReader("[{\"a\":-0.25e2,\"b\":12}]")) { rows.add(it) })
        assertEquals(-25.0, rows[0]["a"] as Double, 0.001)
        assertEquals(12.0, rows[0]["b"] as Double, 0.001)
    }
    @Test fun subredditNamesAreAsciiOnly() {
        assertTrue(RedditWallpapers.isValidSubreddit("EarthPorn_2"))
        assertFalse(RedditWallpapers.isValidSubreddit("café"))
        assertFalse(RedditWallpapers.isValidSubreddit("١٢٣"))
        assertFalse(RedditWallpapers.isValidSubreddit("a"))
        assertFalse(RedditWallpapers.isValidSubreddit("a b"))
    }
    @Test fun iptvSearchIsLocaleIndependent() {
        val cats = IptvLogic.Catalogues(live = listOf(
            IptvLogic.LiveChannel(1L, "IPTV News", "", "1", "", "", "xtream", "", 0, 0)))
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(1, IptvLogic.search(cats, "iptv", emptySet()).live.size)
            assertEquals(1, IptvLogic.search(cats, "IPTV", emptySet()).live.size)
        } finally { Locale.setDefault(old) }
    }
    @Test fun artworkFitNeverCropsPortraitsIntoLandscapeFrames() {
        assertEquals(Artwork.Fit.FIT_COMPLETE, Artwork.landscapeFit(false))
        assertEquals(Artwork.Fit.CROP_FILL, Artwork.landscapeFit(true))
        assertEquals(Artwork.Fit.FIT_COMPLETE, Artwork.headerFit(false))
        assertEquals(Artwork.Fit.CROP_FILL, Artwork.headerFit(true))
    }
    @Test fun pickerLabelsStayUniqueForCraftedNames() {
        // A name that itself ends in "(Profile N)" must not collide
        // with the suffix generated for a duplicate name.
        val labels = ProfileNames.pickerLabels(listOf(1, 2, 3), listOf("Kids", "Kids", "Kids (Profile 1)"))
        assertEquals(3, labels.toSet().size)
        assertEquals(2, labels.indexOf(labels[2]))
        val noneLabels = ProfileNames.pickerLabels(listOf(1, 2), listOf("None", "None (Profile 1)"))
        assertEquals(2, noneLabels.toSet().size)
        assertFalse(noneLabels.contains("None"))
        // Plain unique names pass through untouched.
        assertEquals(listOf("A", "B"), ProfileNames.pickerLabels(listOf(1, 2), listOf("A", "B")))
    }
    @Test fun homeCardsKeepItemSourceAndDirectUrl() {
        val vod = IptvLogic.VodItem(7L, "Film", "", "g1", "Movies", "", "", 0,
            IptvLogic.SRC_M3U, "http://x/movie.mp4")
        val series = IptvLogic.SeriesItem(9L, "Show", "", "g1", "Series", "", "", 0,
            IptvLogic.SRC_M3U, "")
        val cats = IptvLogic.Catalogues(vods = listOf(vod), series = listOf(series))
        val rows = IptvLogic.homeRows(cats, emptyList(), emptyList(), emptySet())
        val movie = rows.single { it.kind == IptvLogic.RowKind.MOVIES }.cards.single()
        assertEquals(IptvLogic.SRC_M3U, movie.source)
        assertEquals("http://x/movie.mp4", movie.directUrl)
        val show = rows.single { it.kind == IptvLogic.RowKind.SERIES }.cards.single()
        assertEquals(IptvLogic.SRC_M3U, show.source)
        val sliced = IptvLogic.homeRowsSliced(emptyList(), emptyList(), emptySet(),
            emptyList(), emptyList(), listOf(vod), listOf(series))
        val slicedMovie = sliced.single { it.kind == IptvLogic.RowKind.MOVIES }.cards.single()
        assertEquals(IptvLogic.SRC_M3U, slicedMovie.source)
        assertEquals("http://x/movie.mp4", slicedMovie.directUrl)
        val slicedShow = sliced.single { it.kind == IptvLogic.RowKind.SERIES }.cards.single()
        assertEquals(IptvLogic.SRC_M3U, slicedShow.source)
    }
    @Test fun streamingStringsRejectRawControlCharacters() {
        try {
            IptvStream.streamArray(StringReader("[{\"a\":\"x\ny\"}]")) {}
            fail("raw control character must be rejected like JsonMini rejects it")
        } catch (e: IllegalArgumentException) { }
        val rows = mutableListOf<Map<String, Any?>>()
        IptvStream.streamArray(StringReader("[{\"a\":\"x\\ny\"}]")) { rows.add(it) }
        assertEquals("x\ny", rows[0]["a"])
    }
    @Test fun sessionStampRejectsFutureStamps() {
        val now = 1_000_000L
        val sessionStart = now - 3_600_000L
        // In-session stamp holds in "every time" mode…
        assertTrue(IptvLocks.stampValid(now - 1_000L, 0, now, sessionStart))
        // …but a future-dated stamp never validates, even in session mode.
        assertFalse(IptvLocks.stampValid(now + 60_000L, 0, now, sessionStart))
        assertFalse(IptvLocks.stampValid(now + 86_400_000L, 0, now, sessionStart))
    }
    @Test fun normalizeServerRejectsSchemeOnlyInput() {
        assertEquals("", IptvLogic.normalizeServer("http://"))
        assertEquals("", IptvLogic.normalizeServer("https://"))
        assertEquals("", IptvLogic.normalizeServer("http:///"))
        assertEquals("", IptvLogic.normalizeServer("http:"))
        // Ordinary inputs keep their established shapes.
        assertEquals("http://example.com", IptvLogic.normalizeServer("example.com/"))
        assertEquals("https://Host:8080", IptvLogic.normalizeServer("https://Host:8080///"))
        assertEquals("http://EXAMPLE.tv", IptvLogic.normalizeServer("EXAMPLE.tv"))
        assertFalse(IptvLogic.account("http://", "u", "p").isConfigured)
    }
    @Test fun layoutCodecRoundTripsCarriageReturns() {
        val data = LayoutData(folders = mutableListOf(
            Folder("f1", "A\rB", mutableListOf(com.mizan.launcher.core.FolderEntry.App("com.example.app")))))
        val decoded = LayoutCodec.decode(LayoutCodec.encode(data))
        assertEquals(1, decoded.folders.size)
        assertEquals("A\rB", decoded.folders[0].name)
    }
    @Test fun redditCacheRoundTripsCarriageReturns() {
        val img = RedditImage("A\rB", "https://i.redd.it/x.jpg", 1, 2, "wallpaper", "https://x")
        val decoded = RedditCacheCodec.decode(RedditCacheCodec.encode(listOf(img)))
        assertEquals(listOf(img), decoded)
        // A literal "%0D" in a title must not decode into a carriage return.
        val tricky = img.copy(title = "100%0Ddone")
        assertEquals(listOf(tricky), RedditCacheCodec.decode(RedditCacheCodec.encode(listOf(tricky))))
    }
    @Test fun redditRssDecodesHexReferences() {
        assertEquals("\uD83D\uDE00", RedditRss.xmlUnescape("&#x1F600;"))
        assertEquals("\uD83D\uDE00", RedditRss.xmlUnescape("&#X1f600;"))
        assertEquals("café", RedditRss.xmlUnescape("caf&#xe9;"))
        assertEquals("�", RedditRss.xmlUnescape("&#x110000;"))
        assertEquals("�", RedditRss.xmlUnescape("&#xD800;"))
    }
}
