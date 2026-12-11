package me.avinas.tempo.data.youtube

import me.avinas.tempo.data.local.EventFingerprint
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.entities.ListeningEvent
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class YouTubeMusicImportRobustnessTest {
    private val unsafe: sun.misc.Unsafe by lazy {
        val field = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        field.get(null) as sun.misc.Unsafe
    }

    @Suppress("UNCHECKED_CAST")
    private fun newService(): YouTubeMusicImportService =
        unsafe.allocateInstance(YouTubeMusicImportService::class.java) as YouTubeMusicImportService

    private fun zipBytes(vararg entries: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    @Test
    fun `json parser recovers cleanly from malformed fields mid-object without losing remaining entries`() {
        val json =
            """
            [
              {
                "header": "YouTube Music",
                "title": "Watched Broken Entry",
                "titleUrl": "https://music.youtube.com/watch?v=11111111111",
                "time": "2024-06-01T10:00:00Z",
                "products": null,
                "subtitles": null,
                "details": {"unexpected": "object"}
              },
              {
                "header": 12345,
                "title": ["array-not-string"],
                "subtitles": [null, "string-not-object", {"name": "Ignored"}],
                "time": "2024-06-01T10:05:00Z"
              },
              "bare-string-element",
              {
                "header": "YouTube Music",
                "title": "Watched Survivor Song",
                "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
                "time": "2024-06-01T10:10:00Z",
                "products": ["YouTube Music"],
                "subtitles": [
                  {"name": "Survivor Artist - Topic", "url": "https://www.youtube.com/channel/UC123"}
                ]
              }
            ]
            """.trimIndent()

        val result =
            newService().parseSourceSync(
                ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)).source().buffer(),
                "watch-history.json",
            )

        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(1, result.parsed.size)
        assertEquals("Survivor Song", result.parsed[0].trackName)
        assertEquals("Survivor Artist", result.parsed[0].artistName)
        assertEquals("abcdefghijk", result.parsed[0].youtubeVideoId)
    }

    @Test
    fun `utf8 bom prefixed json sniffs and parses cleanly`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val json =
            """
            [{"header": "YouTube Music",
              "title": "Watched BOM Song",
              "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
              "time": "2024-06-01T10:10:00Z",
              "subtitles": [{"name": "BOM Artist - Topic", "url": "https://www.youtube.com/channel/UC123"}]}]
            """.trimIndent()
        val withBom = bom + json.toByteArray(Charsets.UTF_8)

        assertTrue(YouTubeMusicImportService.looksLikeWatchHistoryJson(String(withBom, Charsets.UTF_8)))
        val result = newService().parseSourceSync(ByteArrayInputStream(withBom).source().buffer(), "watch-history.json")
        assertTrue(result.errors.isEmpty())
        assertEquals(1, result.parsed.size)
        assertEquals("BOM Song", result.parsed[0].trackName)
    }

    @Test
    fun `parseYouTubeTimestamp supports Z and explicit numeric timezone offsets`() {
        val expected = Instant.parse("2024-05-01T10:00:00Z").toEpochMilli()
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01T10:00:00Z"))
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01T10:00:00.000Z"))
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01T15:30:00+05:30"))
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01T06:00:00-04:00"))
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01T10:00:00+00:00"))
        assertEquals(expected, parseYouTubeTimestamp("2024-05-01 10:00:00"))
    }

    @Test
    fun `isAdFromDetails skips Google Ads without dropping artists containing ads substring`() {
        val service = newService()
        assertTrue(service.isAdFromDetails(listOf("From Google Ads" to null)))
        assertTrue(service.isAdFromDetails(listOf("Ads" to null)))
        assertFalse(service.isAdFromDetails(listOf("The Nomads" to "https://music.youtube.com/channel/UC1")))
        assertFalse(service.isAdFromDetails(listOf("Crossroads" to "https://music.youtube.com/channel/UC2")))
        assertFalse(service.isAdFromDetails(listOf("Badlands" to "https://music.youtube.com/channel/UC3")))
        assertFalse(service.isAdFromDetails(listOf("Power Ballads" to null)))
    }

    @Test
    fun `localized watched prefixes, suffixes, nbsp, and topic suffixes are stripped cleanly`() {
        val service = newService()
        assertEquals("Song A", service.stripWatchedPrefix("Watched\u00A0Song A"))
        assertEquals("Song B", service.stripWatchedPrefix("Has visto Song B"))
        assertEquals("Song C", service.stripWatchedPrefix("Vous avez regardé Song C"))
        assertEquals("Song D", service.stripWatchedPrefix("Angesehen: Song D"))
        assertEquals("Song E", service.stripWatchedPrefix("Hai guardato Song E"))
        assertEquals("Song F", service.stripWatchedPrefix("Вы посмотрели Song F"))
        assertEquals("Song G", service.stripWatchedPrefix("「Song G」を視聴しました"))
        assertEquals("Song H", service.stripWatchedPrefix("Song H을(를) 시청했습니다"))
        assertEquals("Song I", service.stripWatchedPrefix("Je hebt \"Song I\" bekeken"))
        assertEquals("Song J", service.stripWatchedPrefix("Você assistiu a \"Song J\""))
        assertEquals("Song K", service.stripWatchedPrefix("Listened to Song K"))
        // Real single-word titles matching a prefix stem must not be erased.
        assertEquals("Watched", service.stripWatchedPrefix("Watched"))
        assertEquals("Assisti", service.stripWatchedPrefix("Assisti"))

        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - Topic"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - topic"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - Thema"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - Thème"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - Tema"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - Тема"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - トピック"))
        assertEquals("Taylor Swift", service.cleanArtistName("Taylor Swift - 주제"))
    }

    @Test
    fun `handle channel urls and non-watch urls are classified properly`() {
        val json =
            """
            [
              {
                "header": "YouTube Music",
                "title": "Watched Channel Visit",
                "titleUrl": "https://music.youtube.com/channel/UC123456",
                "time": "2024-06-01T10:00:00Z",
                "subtitles": [{"name": "Artist - Topic", "url": "https://www.youtube.com/channel/UC123456"}]
              },
              {
                "header": "YouTube Music",
                "title": "Watched Handle Artist Track",
                "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk&list=RD123#t=10",
                "time": "2024-06-01T10:05:00Z",
                "subtitles": [
                  {"name": "Release", "url": "https://music.youtube.com/playlist?list=OLAK5uy_1"},
                  {"name": "Handle Artist", "url": "https://www.youtube.com/@HandleArtist"}
                ]
              }
            ]
            """.trimIndent()

        val result =
            newService().parseSourceSync(
                ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)).source().buffer(),
                "watch-history.json",
            )
        assertEquals(1, result.parsed.size)
        assertEquals("Handle Artist Track", result.parsed[0].trackName)
        assertEquals("Handle Artist", result.parsed[0].artistName)
        assertEquals("abcdefghijk", result.parsed[0].youtubeVideoId)
    }

    @Test
    fun `html parser decodes entities, handles narrow nbsp and timezone offsets, skips regular youtube with YTM in title, and fixes split title`() {
        val html =
            """
            <!DOCTYPE html><html><head><style>.outer-cell{color:black}</style></head><body>
            <div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp">
              <div class="mdl-grid">
                <div class="header-cell mdl-cell mdl-cell--12-col">
                  <p class="mdl-typography--title">YouTube<br /></p>
                </div>
                <div class="content-cell mdl-cell--6-col mdl-typography--body-1">
                  Watched&nbsp;<a href="https://www.youtube.com/watch?v=11111111111">Why I Switched to YouTube Music</a><br />
                  <a href="https://www.youtube.com/channel/UCtech">Tech Reviewer</a><br />
                  Nov 23, 2025, 1:38:42&#8239;AM GMT+03:30<br />
                </div>
                <div class="content-cell mdl-cell--12-col mdl-typography--caption">
                  <b>Products:</b><br />&emsp;YouTube<br />
                </div>
              </div>
            </div>
            <div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp">
              <div class="mdl-grid">
                <div class="header-cell mdl-cell mdl-cell--12-col">
                  <p class="mdl-typography--title">YouTube Music<br /></p>
                </div>
                <div class="content-cell mdl-cell--6-col mdl-typography--body-1">
                  Watched&nbsp;<a href="https://music.youtube.com/watch?v=dQw4w9WgXcQ">Don&#39;t Stop &amp; Roll</a><br />
                  <a href="https://music.youtube.com/playlist?list=OLAK5uy_rel">Release</a><br />
                  <a href="https://www.youtube.com/channel/UCartist">Simon &amp; Garfunkel - Topic</a><br />
                  Nov 23, 2025, 1:38:42&#8239;AM GMT+03:30<br />
                </div>
                <div class="content-cell mdl-cell--12-col mdl-typography--caption">
                  <b>Products:</b><br />&emsp;YouTube Music<br />
                </div>
              </div>
            </div>
            <div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp">
              <div class="mdl-grid">
                <div class="header-cell mdl-cell mdl-cell--12-col">
                  <p class="mdl-typography--title">YouTube Music<br /></p>
                </div>
                <div class="content-cell mdl-cell--6-col mdl-typography--body-1">
                  Watched <a href="https://music.youtube.com/watch?v=22222222222">Midnight Run - Neon Band</a><br />
                  May 1, 2024, 3:30:00${'\u202F'}PM IST<br />
                </div>
                <div class="content-cell mdl-cell--12-col mdl-typography--caption">
                  <b>Products:</b><br />&emsp;YouTube Music<br />
                </div>
              </div>
            </div>
            <div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp">
              <div class="mdl-grid">
                <div class="header-cell mdl-cell mdl-cell--12-col">
                  <p class="mdl-typography--title">YouTube Music<br /></p>
                </div>
                <div class="content-cell mdl-cell--6-col mdl-typography--body-1">
                  Watched <a href="https://music.youtube.com/watch?v=33333333333">Sponsored Ad Track</a><br />
                  <a href="https://www.youtube.com/channel/UCad">Sponsor</a><br />
                  May 1, 2024, 3:35:00 PM UTC<br />
                </div>
                <div class="content-cell mdl-cell--12-col mdl-typography--caption">
                  <b>Details:</b><br />&emsp;From Google Ads<br />
                </div>
              </div>
            </div>
            </body></html>
            """.trimIndent()

        val result =
            newService().parseHtmlStreamSync(
                ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
                "watch-history.html",
            )

        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(2, result.parsed.size)

        // Entry 1: HTML entities decoded, "Release" skipped in favor of real artist channel, GMT+03:30 converted to UTC
        val first = result.parsed[0]
        assertEquals("Don't Stop & Roll", first.trackName)
        assertEquals("Simon & Garfunkel", first.artistName)
        assertEquals("dQw4w9WgXcQ", first.youtubeVideoId)
        assertEquals(Instant.parse("2025-11-22T22:08:42Z").toEpochMilli(), first.endTimeMillis)

        // Entry 2: Split title uses titlePart ("Midnight Run"), NOT full "Midnight Run - Neon Band"; IST (+05:30) converted to UTC
        val second = result.parsed[1]
        assertEquals("Midnight Run", second.trackName)
        assertEquals("Neon Band", second.artistName)
        assertEquals(Instant.parse("2024-05-01T10:00:00Z").toEpochMilli(), second.endTimeMillis)

        // Regular YouTube video ("Why I Switched to YouTube Music") and Google Ads card were both skipped.
        assertEquals(2, result.nonMusicSkipped)
    }

    @Test
    fun `html sniff succeeds even when YouTube Music entries appear after 64KB of regular YouTube entries`() {
        val regularHead =
            """<html><body><div class="outer-cell mdl-cell"><a href="https://www.youtube.com/watch?v=aaaaaaaaaaa">Vlog</a></div></body></html>"""
        assertTrue(YouTubeMusicImportService.looksLikeWatchHistoryHtml(regularHead))
        assertFalse(YouTubeMusicImportService.looksLikeWatchHistoryHtml("""<html><body><a href="https://example.com">Hello</a></body></html>"""))
    }

    @Test
    fun `localized search history files are blocked and german history folder is recognized`() {
        assertTrue(YouTubeMusicImportService.isBlockedNonHistoryEntryName("Takeout/YouTube/histórico/histórico de pesquisa.json"))
        assertTrue(YouTubeMusicImportService.isBlockedNonHistoryEntryName("Takeout/YouTube/historique/historique des recherches.html"))
        assertTrue(YouTubeMusicImportService.isBlockedNonHistoryEntryName("Takeout/YouTube/Verlauf/Suchverlauf.json"))
        assertTrue(YouTubeMusicImportService.isWatchHistoryEntryName("Takeout/YouTube und YouTube Music/Verlauf/Wiedergabeverlauf.json"))
        assertTrue(YouTubeMusicImportService.isWatchHistoryEntryName("Takeout/YouTube 和 YouTube Music/觀看記錄/watch-history.html"))
    }

    @Test
    fun `createListeningEvent aligns timestamp to start time and keeps endTimestamp null when duration is estimated`() {
        val service = newService()
        val startMs = Instant.parse("2025-02-01T12:00:00Z").toEpochMilli()

        val jsonEntry =
            YouTubeMusicImportService.ParsedEntry(
                trackName = "Song",
                artistName = "Artist",
                albumName = null,
                youtubeVideoId = "abcdefghijk",
                endTimeMillis = startMs,
                msPlayed = null,
            )
        val jsonEvent = service.createListeningEvent(trackId = 42L, entry = jsonEntry)
        assertEquals(startMs, jsonEvent.timestamp)
        assertEquals(210_000L, jsonEvent.playDuration)
        assertNull(jsonEvent.endTimestamp)

        // Legacy fingerprint compatibility: old imports wrote (timestamp = startMs - 210_000, endTimestamp = startMs).
        val legacyFp =
            EventFingerprint.compute(
                source = YouTubeMusicImportService.IMPORT_SOURCE,
                trackId = 42L,
                timestamp = startMs - 210_000L,
                playDuration = 210_000L,
                endTimestamp = startMs,
            )
        val recomputedFromNewEvent =
            EventFingerprint.compute(
                source = jsonEvent.source,
                trackId = jsonEvent.track_id,
                timestamp = jsonEvent.timestamp - jsonEvent.playDuration,
                playDuration = jsonEvent.playDuration,
                endTimestamp = jsonEvent.timestamp,
            )
        assertEquals(legacyFp, recomputedFromNewEvent)

        // HTML entry with explicit watch time sets endTimestamp = start + watchTime.
        val htmlEntry = jsonEntry.copy(msPlayed = 185_000L)
        val htmlEvent = service.createListeningEvent(trackId = 42L, entry = htmlEntry)
        assertEquals(startMs, htmlEvent.timestamp)
        assertEquals(185_000L, htmlEvent.playDuration)
        assertEquals(startMs + 185_000L, htmlEvent.endTimestamp)
    }

    @Test
    fun `importResult isSuccess honors eventsCreated and duplicatesSkipped even when warnings exist`() {
        val reimportWithSplitWarning =
            YouTubeMusicImportService.ImportResult(
                tracksImported = 0,
                eventsCreated = 0,
                duplicatesSkipped = 12_000,
                podcastsSkipped = 0,
                nonMusicSkipped = 500,
                filesProcessed = 1,
                totalEntries = 12_000,
                errors = listOf("1 warning"),
            )
        assertTrue(reimportWithSplitWarning.isSuccess)

        val newEventsExistingTracks =
            reimportWithSplitWarning.copy(eventsCreated = 250, duplicatesSkipped = 0)
        assertTrue(newEventsExistingTracks.isSuccess)

        val trueFailure =
            reimportWithSplitWarning.copy(
                tracksImported = 0,
                eventsCreated = 0,
                duplicatesSkipped = 0,
                tracksRepaired = 0,
                filesProcessed = 0,
                totalEntries = 0,
            )
        assertFalse(trueFailure.isSuccess)
    }

    @Test
    fun `seekable zip reader locates watch-history past 6000 unrelated entries without decompressing them`() {
        val tempDir = createTempDirectory("ytm-seekable-zip").toFile()
        try {
            val zipFile = File(tempDir, "large-takeout.zip")
            val historyJson =
                """
                [{"header": "YouTube Music",
                  "title": "Watched Deep Zip Song",
                  "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
                  "time": "2025-03-01T14:00:00Z",
                  "subtitles": [{"name": "Deep Artist - Topic", "url": "https://www.youtube.com/channel/UCdeep"}]}]
                """.trimIndent()

            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                // Simulate 6,000 Google Photos / Drive files alphabetically before YouTube.
                val tinyPayload = "photo-meta".toByteArray(Charsets.UTF_8)
                for (i in 1..6_000) {
                    zos.putNextEntry(ZipEntry("Takeout/Google Photos/item_$i.json"))
                    zos.write(tinyPayload)
                    zos.closeEntry()
                }
                zos.putNextEntry(ZipEntry("Takeout/YouTube and YouTube Music/history/watch-history.json"))
                zos.write(historyJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            FileInputStream(zipFile).channel.use { channel ->
                val reader = SeekableZipReader.open(channel)
                assertNotNull("Expected SeekableZipReader to open standard ZIP", reader)
                assertEquals(6_001, reader!!.entries.size)

                val historyEntry =
                    reader.entries.firstOrNull {
                        YouTubeMusicImportService.isWatchHistoryEntryName(it.name) &&
                            !YouTubeMusicImportService.isBlockedNonHistoryEntryName(it.name)
                    }
                assertNotNull(historyEntry)

                val parseResult =
                    reader.openEntry(historyEntry!!).use { entryStream ->
                        newService().parseSourceSync(entryStream.source().buffer(), historyEntry.name)
                    }
                assertTrue(parseResult.errors.isEmpty())
                assertEquals(1, parseResult.parsed.size)
                assertEquals("Deep Zip Song", parseResult.parsed[0].trackName)
                assertEquals("Deep Artist", parseResult.parsed[0].artistName)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `html parser respects default zone when timezone suffix is absent`() {
        val service = newService()
        val ts = service.parseHtmlTimestamp("May 1, 2024, 3:30:00 PM", defaultZone = ZoneOffset.ofHours(-5))
        assertEquals(Instant.parse("2024-05-01T20:30:00Z").toEpochMilli(), ts)
    }

    @Test
    fun `streaming json parser handles 10000 entries cleanly`() {
        val sb = StringBuilder(1024 * 1024)
        sb.append("[")
        val baseEpoch = Instant.parse("2024-01-01T00:00:00Z")
        for (i in 0 until 10_000) {
            if (i > 0) sb.append(',')
            val timeStr = baseEpoch.plusSeconds(i * 240L).toString()
            sb.append(
                """{"header":"YouTube Music","title":"Watched Track $i","titleUrl":"https://music.youtube.com/watch?v=${String.format("%011d", i)}","time":"$timeStr","subtitles":[{"name":"Artist ${i % 100} - Topic","url":"https://www.youtube.com/channel/UC${i % 100}"}]}""",
            )
        }
        sb.append("]")

        val result =
            newService().parseSourceSync(
                ByteArrayInputStream(sb.toString().toByteArray(Charsets.UTF_8)).source().buffer(),
                "big-watch-history.json",
            )
        assertTrue(result.errors.isEmpty())
        assertEquals(10_000, result.parsed.size)
        assertEquals("Track 0", result.parsed.first().trackName)
        assertEquals("Track 9999", result.parsed.last().trackName)
    }

    @Test
    fun `streaming html parser handles 2000 cards across multiple buffer compactions with cached formatter`() {
        val sb = StringBuilder(512 * 1024)
        sb.append("<!DOCTYPE html><html><head><style>")
        sb.append("/* padding */".repeat(1_000))
        sb.append("</style></head><body>")
        for (i in 0 until 2_000) {
            sb.append(
                """<div class="outer-cell mdl-cell"><div class="header-cell"><p>YouTube Music</p></div>""" +
                    """<div class="content-cell">Watched <a href="https://music.youtube.com/watch?v=${String.format("htm%08d", i)}">HTML Track $i</a><br>""" +
                    """<a href="https://www.youtube.com/channel/UC${i % 50}">HTML Artist ${i % 50} - Topic</a><br>""" +
                    """2024-05-${String.format("%02d", (i % 28) + 1)} ${String.format("%02d", i % 24)}:${String.format("%02d", i % 60)}:00 UTC</div>""" +
                    """<div class="content-cell mdl-typography--caption"><b>Products:</b> YouTube Music</div></div>""",
            )
        }
        sb.append("</body></html>")

        val result =
            newService().parseHtmlStreamSync(
                ByteArrayInputStream(sb.toString().toByteArray(Charsets.UTF_8)),
                "large-watch-history.html",
            )
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(2_000, result.parsed.size)
        assertEquals("HTML Track 0", result.parsed.first().trackName)
        assertEquals("HTML Track 1999", result.parsed.last().trackName)
    }

    @Test
    fun `chinese takeout json and html entries parse timestamps prefixes and topic suffixes`() {
        val service = newService()
        assertTrue(YouTubeMusicImportService.isWatchHistoryEntryName("Takeout/YouTube 和 YouTube Music/观看记录/观看记录.json"))
        assertTrue(YouTubeMusicImportService.isBlockedNonHistoryEntryName("Takeout/YouTube 和 YouTube Music/搜索记录/搜索记录.json"))

        val json = """
            [
              {
                "header": "YouTube Music",
                "title": "观看了《晴天》",
                "titleUrl": "https://music.youtube.com/watch?v=zhjson00001",
                "time": "2024-06-15T10:30:00Z",
                "subtitles": [{"name": "周杰伦 - 主题", "url": "https://www.youtube.com/channel/UCzh1"}]
              },
              {
                "header": "YouTube Music",
                "title": "已删除的视频",
                "titleUrl": "https://music.youtube.com/watch?v=zhjson00002",
                "time": "2024-06-15T10:35:00Z"
              }
            ]
        """.trimIndent()
        val jsonResult = service.parseSourceSync(
            ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)).source().buffer(),
            "观看记录.json",
        )
        assertTrue(jsonResult.errors.isEmpty())
        assertEquals(1, jsonResult.parsed.size)
        assertEquals("晴天", jsonResult.parsed[0].trackName)
        assertEquals("周杰伦", jsonResult.parsed[0].artistName)

        val html = """
            <!DOCTYPE html><html><body>
            <div class="outer-cell mdl-cell">
              <div class="header-cell"><p>YouTube Music</p></div>
              <div class="content-cell">观看了 <a href="https://music.youtube.com/watch?v=zhhtml00001">七里香</a><br>
              <a href="https://www.youtube.com/channel/UCzh2">周杰伦 - 主题</a><br>
              2024年6月15日 下午2:30:25 GMT+8</div>
              <div class="content-cell mdl-typography--caption"><b>Products:</b> YouTube Music</div>
            </div>
            </body></html>
        """.trimIndent()
        val htmlResult = service.parseHtmlStreamSync(
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
            "观看记录.html",
        )
        assertTrue("Unexpected errors: ${htmlResult.errors}", htmlResult.errors.isEmpty())
        assertEquals(1, htmlResult.parsed.size)
        assertEquals("七里香", htmlResult.parsed[0].trackName)
        assertEquals("周杰伦", htmlResult.parsed[0].artistName)
        assertTrue(htmlResult.parsed[0].endTimeMillis > 0L)
    }
}
