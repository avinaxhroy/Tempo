package me.avinas.tempo.ui.details

import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.repository.ArtistMergeRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class MergeArtistViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private inline fun <reified T : Any> createProxy(
        crossinline handler: (methodName: String, args: Array<Any?>?) -> Any?
    ): T {
        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java)
        ) { _, method, args ->
            val result = handler(method.name, args)
            if (result != null) {
                result
            } else if (method.returnType == List::class.java) {
                emptyList<Any>()
            } else if (method.returnType == java.lang.Boolean.TYPE) {
                false
            } else {
                null
            }
        } as T
    }

    private fun <T> allocateInstance(clazz: Class<T>): T {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        @Suppress("UNCHECKED_CAST")
        return unsafe.allocateInstance(clazz) as T
    }

    private fun createFakeDatabase(): AppDatabase {
        val clazz = Class.forName("me.avinas.tempo.data.local.AppDatabase_Impl")
        @Suppress("UNCHECKED_CAST")
        return allocateInstance(clazz as Class<AppDatabase>)
    }

    @Test
    fun `searchArtists returns artists with imageUrl and excludes source artist`() = runTest(testDispatcher) {
        val artistsList = listOf(
            Artist(
                id = 2L,
                name = "Target Artist",
                imageUrl = "https://example.com/artist_photo.jpg"
            )
        )

        val customRepo = object : ArtistMergeRepository(
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createFakeDatabase(),
            createProxy { _, _ -> null },
            NoOpAnalyticsTracker()
        ) {
            override suspend fun searchArtists(query: String, excludeArtistId: Long?): List<Artist> {
                return artistsList.filter { it.id != excludeArtistId }
            }
        }

        val viewModel = MergeArtistViewModel(customRepo)

        viewModel.setSource(Artist(id = 1L, name = "Source Artist", imageUrl = null))
        viewModel.onQueryChange("Target")
        advanceUntilIdle()

        val results = viewModel.uiState.value.searchResults
        assertEquals(1, results.size)
        assertEquals(2L, results[0].id)
        assertEquals("https://example.com/artist_photo.jpg", results[0].imageUrl)
    }

    @Test
    fun `multi-select merge keeps the most played artist by default and merges the rest into it`() = runTest(testDispatcher) {
        val source = Artist(id = 1L, name = "Drake - Topic", imageUrl = null)
        val real = Artist(id = 2L, name = "Drake", imageUrl = null)
        val stray = Artist(id = 3L, name = "drake.", imageUrl = null)
        var mergedInto: Pair<Long, List<Long>>? = null

        val customRepo = object : ArtistMergeRepository(
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createFakeDatabase(),
            createProxy { _, _ -> null },
            NoOpAnalyticsTracker()
        ) {
            override suspend fun searchArtists(query: String, excludeArtistId: Long?): List<Artist> =
                listOf(real, stray)

            override suspend fun getPlayCounts(artistIds: List<Long>): Map<Long, Int> =
                mapOf(1L to 12, 2L to 940, 3L to 3).filterKeys { it in artistIds }

            override suspend fun mergeArtistsInto(keepArtistId: Long, otherArtistIds: List<Long>): Int {
                mergedInto = keepArtistId to otherArtistIds
                return otherArtistIds.size
            }
        }

        val viewModel = MergeArtistViewModel(customRepo)
        viewModel.setSource(source)
        viewModel.onQueryChange("drake")
        advanceUntilIdle()

        viewModel.toggleSelection(real)
        viewModel.toggleSelection(stray)
        viewModel.openConfirm()
        assertEquals(2L, viewModel.uiState.value.keepArtistId)

        viewModel.confirmMerge()
        advanceUntilIdle()

        assertEquals(2L to listOf(1L, 3L), mergedInto)
        val status = viewModel.uiState.value.mergeStatus
        assertEquals(ArtistMergeStatus.Success(keptArtistId = 2L, sourceKept = false), status)
    }

    @Test
    fun `merging from an unsaved artist page reports NotSaved instead of failing silently`() = runTest(testDispatcher) {
        val customRepo = object : ArtistMergeRepository(
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createProxy { _, _ -> null },
            createFakeDatabase(),
            createProxy { _, _ -> null },
            NoOpAnalyticsTracker()
        ) {}

        val viewModel = MergeArtistViewModel(customRepo)
        viewModel.setSource(Artist(id = 0L, name = "Unsaved", imageUrl = null))
        viewModel.toggleSelection(Artist(id = 5L, name = "Other", imageUrl = null))
        viewModel.confirmMerge()
        advanceUntilIdle()

        assertEquals(ArtistMergeStatus.NotSaved, viewModel.uiState.value.mergeStatus)
        assertNotNull(viewModel.uiState.value.source)
    }
}
