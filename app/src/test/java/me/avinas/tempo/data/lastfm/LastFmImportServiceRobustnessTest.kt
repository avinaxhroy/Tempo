package me.avinas.tempo.data.lastfm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.LastFmImportMetadata
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.lastfm.LastFmApi
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.data.remote.lastfm.LastFmImage
import me.avinas.tempo.data.remote.lastfm.LastFmLovedTracks
import me.avinas.tempo.data.remote.lastfm.LastFmLovedTracksResponse
import me.avinas.tempo.data.remote.lastfm.LastFmPaginationAttr
import me.avinas.tempo.data.remote.lastfm.LastFmRecentTracks
import me.avinas.tempo.data.remote.lastfm.LastFmRecentTracksResponse
import me.avinas.tempo.data.remote.lastfm.LastFmScrobble
import me.avinas.tempo.data.remote.lastfm.LastFmScrobbleAlbum
import me.avinas.tempo.data.remote.lastfm.LastFmScrobbleArtist
import me.avinas.tempo.data.remote.lastfm.LastFmScrobbleDate
import me.avinas.tempo.data.remote.lastfm.LastFmTopTracks
import me.avinas.tempo.data.remote.lastfm.LastFmTopTracksResponse
import me.avinas.tempo.data.remote.lastfm.LastFmUser
import me.avinas.tempo.data.remote.lastfm.LastFmUserInfoResponse
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.RoomTrackRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.File
import java.lang.reflect.Proxy
import kotlin.io.path.createTempDirectory

/**
 * End-to-end integration tests for [LastFmImportService] against a real in-memory Room database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LastFmImportServiceRobustnessTest {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = createTempDirectory("lastfm-integration").toFile()
        database =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `discoverUser fails fast on private recent tracks even when getUserInfo succeeds`() =
        runTest {
            val api =
                fakeApi(
                    onUserInfo = {
                        Response.success(
                            LastFmUserInfoResponse(
                                user = LastFmUser(name = "PrivateUser", playcount = "42000"),
                            ),
                        )
                    },
                    onRecentTracks = { _, _, _ ->
                        Response.error(
                            403,
                            """{"error":17,"message":"Login: User required to be logged in"}"""
                                .toResponseBody("application/json".toMediaType()),
                        )
                    },
                )

            val service = createService(api)
            val result = service.discoverUser("  privateuser ")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is LastFmImportService.LastFmApiError.PrivateProfile)
            assertTrue(service.progress.value is LastFmImportService.ImportProgress.Failed)
        }

    @Test
    fun `discoverUser maps HTTP 403 error 33 to ProRequired instead of PrivateProfile`() =
        runTest {
            val api =
                fakeApi(
                    onUserInfo = {
                        Response.error(
                            403,
                            """{"message":"Pro Required - The owner of this API key must have an active Pro subscription to call this method","error":33}"""
                                .toResponseBody("application/json".toMediaType()),
                        )
                    },
                )

            val storage = createTestApiKeyStorage()
            val service = createService(api, preseedApiKey = null, apiKeyStorage = storage)
            val result = service.discoverUser("alice", rawApiKey = "non-pro-key")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is LastFmImportService.LastFmApiError.ProRequired)
            assertFalse(storage.hasApiKey())
        }

    @Test
    fun `discoverUser with no saved or supplied API key fails fast with MissingApiKey`() =
        runTest {
            var apiCalled = false
            val api =
                fakeApi(
                    onUserInfo = {
                        apiCalled = true
                        Response.success(LastFmUserInfoResponse(user = LastFmUser(name = "alice", playcount = "10")))
                    },
                )

            val storage = createTestApiKeyStorage()
            val service = createService(api, preseedApiKey = null, apiKeyStorage = storage)
            val result = service.discoverUser("alice")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is LastFmImportService.LastFmApiError.MissingApiKey)
            assertFalse(apiCalled)
        }

    @Test
    fun `discoverUser persists supplied API key only after discovery succeeds`() =
        runTest {
            val api = fakeApi()
            val storage = createTestApiKeyStorage()
            val service = createService(api, preseedApiKey = null, apiKeyStorage = storage)

            val result = service.discoverUser("alice", rawApiKey = "  my-pro-key-123  ")

            assertTrue(result.isSuccess)
            assertEquals("my-pro-key-123", storage.getApiKey())
        }

    @Test
    fun `verifyAndSaveApiKey persists on success and rejects without persisting on error 33`() =
        runTest {
            val storage = createTestApiKeyStorage()
            val rejectingApi =
                fakeApi(
                    onUserInfo = {
                        Response.error(
                            403,
                            """{"message":"Pro Required","error":33}"""
                                .toResponseBody("application/json".toMediaType()),
                        )
                    },
                )
            val rejectingService = createService(rejectingApi, preseedApiKey = null, apiKeyStorage = storage)

            val rejected = rejectingService.verifyAndSaveApiKey("non-pro-key", "alice")
            assertTrue(rejected.isFailure)
            assertTrue(rejected.exceptionOrNull() is LastFmImportService.LastFmApiError.ProRequired)
            assertFalse(storage.hasApiKey())

            val acceptingService = createService(fakeApi(), preseedApiKey = null, apiKeyStorage = storage)
            val accepted = acceptingService.verifyAndSaveApiKey("valid-pro-key", "alice")
            assertTrue(accepted.isSuccess)
            assertEquals("valid-pro-key", storage.getApiKey())
        }

    @Test
    fun `verifyAndSaveApiKey rejects unexpected response with null user without saving`() =
        runTest {
            val storage = createTestApiKeyStorage()
            val emptyUserApi = fakeApi(onUserInfo = { Response.success(LastFmUserInfoResponse(user = null)) })
            val service = createService(emptyUserApi, preseedApiKey = null, apiKeyStorage = storage)

            val result = service.verifyAndSaveApiKey("valid-looking-key", "alice")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is LastFmImportService.LastFmApiError.InvalidApiKey)
            assertFalse(storage.hasApiKey())
        }

    @Test
    fun `LastFmApiKeyStorage updates hasApiKeyFlow and returns false when prefs drop writes`() {
        val storage = createTestApiKeyStorage()
        assertFalse(storage.hasApiKeyFlow.value)

        assertTrue(storage.saveApiKey("pro-key-1"))
        assertTrue(storage.hasApiKeyFlow.value)

        storage.clearApiKey()
        assertFalse(storage.hasApiKeyFlow.value)

        // Simulate broken Android Keystore dropping writes while returning null on reads
        val droppingEditor =
            object : android.content.SharedPreferences.Editor {
                override fun putString(key: String?, value: String?) = this
                override fun putStringSet(key: String?, values: MutableSet<String>?) = this
                override fun putInt(key: String?, value: Int) = this
                override fun putLong(key: String?, value: Long) = this
                override fun putFloat(key: String?, value: Float) = this
                override fun putBoolean(key: String?, value: Boolean) = this
                override fun remove(key: String?) = this
                override fun clear() = this
                override fun commit() = true
                override fun apply() {}
            }
        val droppingPrefs =
            proxy<android.content.SharedPreferences> { method, _ ->
                when (method.name) {
                    "edit" -> droppingEditor
                    "getString" -> null
                    else -> null
                }
            }
        val brokenStorage = LastFmApiKeyStorage.forTesting(droppingPrefs)
        assertFalse(brokenStorage.saveApiKey("pro-key-2"))
        assertFalse(brokenStorage.hasApiKeyFlow.value)
    }

    @Test
    fun `LastFmEnrichmentService trips circuit breaker on HTTP 401 and error 33`() =
        runTest {
            val storage = createTestApiKeyStorage()
            storage.saveApiKey("bad-key")

            val api =
                proxy<LastFmApi> { method, _ ->
                    when (method.name) {
                        "getArtistTopTags" ->
                            Response.error<me.avinas.tempo.data.remote.lastfm.LastFmTopTagsResponse>(
                                403,
                                """{"message":"Pro Required","error":33}"""
                                    .toResponseBody("application/json".toMediaType()),
                            )
                        "getTrackInfo" ->
                            Response.error<me.avinas.tempo.data.remote.lastfm.LastFmScrobbleResponse>(
                                401,
                                """{"message":"Invalid API key","error":10}"""
                                    .toResponseBody("application/json".toMediaType()),
                            )
                        else -> null
                    }
                }
            val enrichment =
                me.avinas.tempo.data.enrichment.LastFmEnrichmentService(
                    lastFmApi = api,
                    apiKeyStorage = storage,
                    enrichedMetadataDao = database.enrichedMetadataDao(),
                )

            assertTrue(enrichment.isAvailable())
            enrichment.searchTrackInfo("Creep", "Radiohead")
            assertFalse(enrichment.isAvailable())
        }

    @Test
    fun `startImport aborts immediately on fatal HTTP 200 body error without infinite loop`() =
        runTest {
            var recentCalls = 0
            val api =
                fakeApi(
                    onRecentTracks = { _, _, _ ->
                        recentCalls++
                        Response.success(
                            LastFmRecentTracksResponse(
                                error = 26,
                                message = "Suspended API key",
                            ),
                        )
                    },
                )

            val service = createService(api)
            val result =
                service.startImport(
                    rawUsername = "alice",
                    tier = LastFmImportService.Companion.Tiers.STANDARD,
                    totalScrobbles = 10_000L,
                )

            assertTrue(result.isFailure)
            assertEquals(1, recentCalls)
            assertTrue(service.progress.value is LastFmImportService.ImportProgress.Failed)
            assertFalse(service.progress.value is LastFmImportService.ImportProgress.Completed)

            val savedRow = database.lastFmImportMetadataDao().getLatestForUsername("ALICE")
            assertNotNull(savedRow)
            assertEquals(LastFmImportMetadata.STATUS_FAILED, savedRow!!.status)
        }

    @Test
    fun `startImport walks backwards with decreasing to cursor, links artists, and deduplicates archive reruns`() =
        runTest {
            val requestedCursors = mutableListOf<Pair<Long?, Int>>()
            val nowSec = System.currentTimeMillis() / 1000L
            val recentSec = nowSec - 3_600L // 1 hour ago -> active
            val oldSec = nowSec - (3L * 365L * 24L * 3600L) // 3 years ago -> archived under QUICK tier

            fun buildApi(): LastFmApi {
                requestedCursors.clear()
                var callNum = 0
                return fakeApi(
                    onRecentTracks = { page, _, to ->
                        requestedCursors.add(to to page)
                        callNum++
                        when (callNum) {
                            1 ->
                                Response.success(
                                    LastFmRecentTracksResponse(
                                        recenttracks =
                                            LastFmRecentTracks(
                                                attr = LastFmPaginationAttr(page = "1", totalPages = "2", total = "3"),
                                                track =
                                                    listOf(
                                                        scrobble(
                                                            title = "Recent Song",
                                                            artist = "Radiohead",
                                                            utsSec = recentSec,
                                                            imageUrl = "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png",
                                                        ),
                                                        scrobble(
                                                            title = "Old Song",
                                                            artist = "Burial",
                                                            utsSec = oldSec + 60L,
                                                        ),
                                                    ),
                                            ),
                                    ),
                                )
                            else ->
                                Response.success(
                                    LastFmRecentTracksResponse(
                                        recenttracks =
                                            LastFmRecentTracks(
                                                attr = LastFmPaginationAttr(page = "1", totalPages = "1", total = "1"),
                                                track =
                                                    listOf(
                                                        scrobble(
                                                            title = "Older Song",
                                                            artist = "Aphex Twin",
                                                            utsSec = oldSec,
                                                        ),
                                                    ),
                                            ),
                                    ),
                                )
                        }
                    },
                )
            }

            // First run
            val service1 = createService(buildApi())
            val firstResult =
                service1.startImport(
                    rawUsername = "alice",
                    tier = LastFmImportService.Companion.Tiers.QUICK,
                    totalScrobbles = 3L,
                ).getOrThrow()

            assertTrue(firstResult.success)
            assertEquals(1L, firstResult.eventsImported)
            assertEquals(2L, firstResult.scrobblesArchived)
            assertEquals(2, requestedCursors.size)
            assertEquals(1, requestedCursors[0].second)
            assertEquals(1, requestedCursors[1].second)
            assertEquals(oldSec + 61L, requestedCursors[1].first)

            // Placeholder star artwork must be stripped to null
            val activeTrack = database.trackDao().findByTitleAndArtist("Recent Song", "Radiohead")
            assertNotNull(activeTrack)
            assertNull(activeTrack!!.albumArtUrl)
            // Artist linking ran for newly created active track
            assertTrue(database.artistDao().getAllArtistsSync().any { it.name.equals("Radiohead", ignoreCase = true) })

            // Earliest scrobble cursor was persisted
            val meta = database.lastFmImportMetadataDao().getLatestCompletedForUsername("alice")
            assertNotNull(meta)
            assertEquals(oldSec * 1000L, meta!!.earliestScrobble)

            // Second run with exact same data must report alreadyImported = true (archive dupes counted!)
            val service2 = createService(buildApi())
            val rerunResult =
                service2.startImport(
                    rawUsername = "alice",
                    tier = LastFmImportService.Companion.Tiers.QUICK,
                    totalScrobbles = 3L,
                ).getOrThrow()

            assertTrue(rerunResult.success)
            assertEquals(0L, rerunResult.eventsImported)
            assertEquals(0L, rerunResult.scrobblesArchived)
            assertTrue(rerunResult.alreadyImported)
        }

    @Test
    fun `syncNewScrobbles isolates import progress flow and detects HTTP 200 API errors`() =
        runTest {
            database.userPreferencesDao().upsert(
                UserPreferences(lastfmUsername = "alice", lastfmConnected = true),
            )
            database.lastFmImportMetadataDao().insert(
                LastFmImportMetadata(
                    lastfmUsername = "alice",
                    importTier = "STANDARD",
                    activeTrackThreshold = 1000,
                    recentMonthsIncluded = 12,
                    totalScrobblesFound = 500,
                    status = LastFmImportMetadata.STATUS_COMPLETED,
                    lastSyncCursor = 1_700_000_000L,
                    importCompletedAt = 1_700_000_000_000L,
                ),
            )

            val api =
                fakeApi(
                    onRecentTracks = { _, _, _ ->
                        Response.success(
                            LastFmRecentTracksResponse(
                                error = 17,
                                message = "Login required",
                            ),
                        )
                    },
                )

            val service = createService(api)
            assertEquals(LastFmImportService.ImportProgress.Idle, service.progress.value)

            val syncResult = service.syncNewScrobbles()
            assertTrue(syncResult.isFailure)
            assertTrue(syncResult.exceptionOrNull() is LastFmImportService.LastFmApiError.PrivateProfile)
            assertEquals(LastFmImportService.ImportProgress.Idle, service.progress.value)
        }

    @Test
    fun `startFileImport streams offline CSV into active events and archive and promotes with IMPORT_SOURCE`() =
        runTest {
            val nowSec = System.currentTimeMillis() / 1000L
            val recentSec = nowSec - 7_200L
            val oldSec = nowSec - (4L * 365L * 24L * 3600L)

            val csvFile =
                File(tempDir, "history.csv").apply {
                    writeText(
                        """
                        uts,utc_time,artist,album,track
                        $recentSec,14 Nov 2025 12:00,Daft Punk,Discovery,Aerodynamic
                        $oldSec,10 Jan 2020 08:00,Boards of Canada,Geogaddi,Julie and Candy
                        """.trimIndent(),
                    )
                }

            val service = createService(fakeApi())
            // Copy into cacheDir/lastfm_imports so deleteStagedImportFile works cleanly
            val stagedDir = File(context.cacheDir, "lastfm_imports").apply { mkdirs() }
            val stagedFile = File(stagedDir, "lfm_import_test.csv").apply { writeText(csvFile.readText()) }

            val result =
                service.startFileImport(
                    stagedFilePath = stagedFile.absolutePath,
                    displayName = "history.csv",
                    tier = LastFmImportService.TierConfig("TEST", topTracksCount = 0, recentMonths = 3, estimatedCoverage = 50),
                ).getOrThrow()

            assertTrue(result.success)
            assertEquals(1L, result.eventsImported)
            assertEquals(1L, result.scrobblesArchived)
            assertFalse(stagedFile.exists())

            // Promote the archived track and verify source == IMPORT_SOURCE (not ".promoted")
            val archivedRows = database.scrobbleArchiveDao().getAll()
            assertEquals(1, archivedRows.size)
            val promo = service.promoteFromArchive(archivedRows.single().id).getOrThrow()
            assertEquals(1, promo.eventsCreated)

            val promotedTrack = database.trackDao().findByTitleAndArtist("Julie and Candy", "Boards of Canada")!!
            val promotedEvents = database.listeningEventDao().getEventsForTrack(promotedTrack.id)
            assertEquals(1, promotedEvents.size)
            assertEquals(LastFmImportService.IMPORT_SOURCE, promotedEvents.single().source)

            // Verify batched searchUnified() returns accurate play count + timestamps
            val searchResults = service.searchUnified("Aerodynamic")
            assertEquals(1, searchResults.size)
            assertEquals(1, searchResults.single().playCount)
            assertEquals(recentSec * 1000L, searchResults.single().firstPlayed)
            assertEquals(recentSec * 1000L, searchResults.single().lastPlayed)
        }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun scrobble(
        title: String,
        artist: String,
        utsSec: Long,
        imageUrl: String? = null,
    ) = LastFmScrobble(
        name = title,
        artist = LastFmScrobbleArtist(text = artist),
        album = LastFmScrobbleAlbum(name = "Album"),
        date = LastFmScrobbleDate(uts = utsSec.toString()),
        image = imageUrl?.let { listOf(LastFmImage(url = it, size = "extralarge")) },
    )

    private fun fakeApi(
        onUserInfo: () -> Response<LastFmUserInfoResponse> = {
            Response.success(LastFmUserInfoResponse(user = LastFmUser(name = "alice", playcount = "10")))
        },
        onRecentTracks: (page: Int, from: Long?, to: Long?) -> Response<LastFmRecentTracksResponse> = { _, _, _ ->
            Response.success(
                LastFmRecentTracksResponse(
                    recenttracks = LastFmRecentTracks(track = emptyList(), attr = LastFmPaginationAttr(totalPages = "0")),
                ),
            )
        },
    ): LastFmApi =
        proxy { method, args ->
            when (method.name) {
                "getUserInfo" -> onUserInfo()
                "getRecentTracks" -> {
                    val page = (args?.getOrNull(5) as? Int) ?: 1
                    val from = args?.getOrNull(7) as? Long
                    val to = args?.getOrNull(8) as? Long
                    onRecentTracks(page, from, to)
                }
                "getLovedTracks" ->
                    Response.success(
                        LastFmLovedTracksResponse(
                            lovedtracks = LastFmLovedTracks(track = emptyList(), attr = LastFmPaginationAttr(totalPages = "0")),
                        ),
                    )
                "getTopTracks" ->
                    Response.success(
                        LastFmTopTracksResponse(
                            toptracks = LastFmTopTracks(track = emptyList(), attr = LastFmPaginationAttr(totalPages = "0")),
                        ),
                    )
                else -> null
            }
        }

    private fun createTestApiKeyStorage(): LastFmApiKeyStorage =
        LastFmApiKeyStorage.forTesting(
            context.getSharedPreferences("test_lastfm_key_${System.nanoTime()}", Context.MODE_PRIVATE),
        )

    private fun createService(
        api: LastFmApi,
        preseedApiKey: String? = "test-pro-api-key",
        apiKeyStorage: LastFmApiKeyStorage = createTestApiKeyStorage(),
    ): LastFmImportService {
        if (preseedApiKey != null) {
            apiKeyStorage.saveApiKey(preseedApiKey)
        }
        val trackRepository =
            RoomTrackRepository(
                context = context,
                dao = database.trackDao(),
                trackArtistDao = database.trackArtistDao(),
                manualContentMarkDao = database.manualContentMarkDao(),
                enrichedMetadataDao = database.enrichedMetadataDao(),
            )
        val trackResolver = TrackResolver(trackRepository, database.trackAliasDao())
        val artistLinkingService =
            ArtistLinkingService(
                trackDao = database.trackDao(),
                artistDao = database.artistDao(),
                trackArtistDao = database.trackArtistDao(),
                artistAliasDao = database.artistAliasDao(),
            )
        val statsRepository = proxy<StatsRepository> { _, _ -> null }
        val listeningRepository = proxy<ListeningRepository> { _, _ -> null }

        return LastFmImportService(
            context = context,
            lastFmApi = api,
            apiKeyStorage = apiKeyStorage,
            trackRepository = trackRepository,
            trackResolver = trackResolver,
            listeningRepository = listeningRepository,
            artistLinkingService = artistLinkingService,
            enrichedMetadataDao = database.enrichedMetadataDao(),
            userPreferencesDao = database.userPreferencesDao(),
            importMetadataDao = database.lastFmImportMetadataDao(),
            scrobbleArchiveDao = database.scrobbleArchiveDao(),
            listeningEventDao = database.listeningEventDao(),
            appDatabase = database,
            statsRepository = statsRepository,
        )
    }

    private inline fun <reified T : Any> proxy(
        crossinline handler: (method: java.lang.reflect.Method, args: Array<Any?>?) -> Any?,
    ): T =
        Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { _, method, args ->
            if (method.name == "toString") return@newProxyInstance "Fake${T::class.java.simpleName}"
            if (method.name == "hashCode") return@newProxyInstance System.identityHashCode(this)
            if (method.name == "equals") return@newProxyInstance false
            val res = handler(method, args)
            when {
                res != null -> res
                method.returnType == List::class.java -> emptyList<Any>()
                method.returnType == java.lang.Boolean.TYPE -> false
                method.returnType == java.lang.Integer.TYPE -> 0
                method.returnType == java.lang.Long.TYPE -> 0L
                else -> null
            }
        } as T
}
