package me.avinas.tempo.ui.settings

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.avinas.tempo.data.analytics.AnalyticsEvent
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.ImportRun
import me.avinas.tempo.data.desktop.ExtensionPlaysImportService
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.TrackResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.InputStream
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExtensionImportViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun allocateTrackResolver(): TrackResolver = allocateInstance(TrackResolver::class.java)

    private fun allocateArtistLinking(): ArtistLinkingService = allocateInstance(ArtistLinkingService::class.java)

    private fun allocateRefreshCoordinator(): RefreshCoordinator = allocateInstance(RefreshCoordinator::class.java)

    private fun fakeListeningEventDao(): ListeningEventDao =
        Proxy.newProxyInstance(
            ListeningEventDao::class.java.classLoader,
            arrayOf(ListeningEventDao::class.java),
        ) { _, method, _ ->
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                List::class.java -> emptyList<Any>()
                else -> null
            }
        } as ListeningEventDao

    @Suppress("UNCHECKED_CAST")
    private fun <T> allocateInstance(clazz: Class<T>): T {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        return unsafe.allocateInstance(clazz) as T
    }

    private fun createViewModel(recordedEvents: MutableList<AnalyticsEvent> = mutableListOf()): ExtensionImportViewModel {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val service =
            ExtensionPlaysImportService(
                context = context,
                trackResolver = allocateTrackResolver(),
                listeningEventDao = fakeListeningEventDao(),
                artistLinkingService = allocateArtistLinking(),
                refreshCoordinator = allocateRefreshCoordinator(),
            )
        val tracker =
            object : AnalyticsTracker {
                override fun track(event: AnalyticsEvent) {
                    recordedEvents.add(event)
                }

                override suspend fun canReport(): Boolean = false

                override suspend fun flush() = Unit

                override suspend fun purge() = Unit
            }
        return ExtensionImportViewModel(service, tracker)
    }

    @Test
    fun `clearSelectedUris empties selection and stays Idle`() {
        val viewModel = createViewModel()
        val uri = Uri.parse("content://test/plays.json")

        viewModel.setSelectedUris(listOf(uri))
        assertEquals(listOf(uri), viewModel.selectedUris.value)

        viewModel.clearSelectedUris()
        assertTrue(viewModel.selectedUris.value.isEmpty())
        assertEquals(ExtensionImportUiState.Idle, viewModel.uiState.value)
    }

    @Test
    fun `resetUiToIdle clears error state while preserving selectedUris for retry`() =
        runTest(testDispatcher) {
            val viewModel = createViewModel()
            val uri = Uri.parse("content://test/missing.json")
            viewModel.setSelectedUris(listOf(uri))

            // Start with empty selection check first by forcing an error from no files
            viewModel.clearSelectedUris()
            viewModel.startImport()
            assertTrue(viewModel.uiState.value is ExtensionImportUiState.Error)

            viewModel.setSelectedUris(listOf(uri))
            viewModel.resetUiToIdle()

            assertEquals(ExtensionImportUiState.Idle, viewModel.uiState.value)
            assertEquals(listOf(uri), viewModel.selectedUris.value)
        }

    @Test
    fun `cancelImport cancels in-flight job cleanly without emitting Error or FAILED analytics`() =
        runTest(testDispatcher) {
            val recordedEvents = mutableListOf<AnalyticsEvent>()
            val viewModel = createViewModel(recordedEvents)
            val context = ApplicationProvider.getApplicationContext<Application>()
            val uri = Uri.parse("content://test/slow_plays.json")

            val openedLatch = CountDownLatch(1)
            val releaseLatch = CountDownLatch(1)
            val blockingStream =
                object : InputStream() {
                    private val payload = "[]".toByteArray()
                    private var idx = 0

                    override fun read(): Int {
                        if (idx == 0) {
                            openedLatch.countDown()
                            releaseLatch.await(3, TimeUnit.SECONDS)
                        }
                        return if (idx < payload.size) payload[idx++].toInt() and 0xFF else -1
                    }
                }
            shadowOf(context.contentResolver).registerInputStream(uri, blockingStream)

            viewModel.setSelectedUris(listOf(uri))
            viewModel.startImport()
            assertEquals(ExtensionImportUiState.Importing, viewModel.uiState.value)

            testScheduler.runCurrent()
            assertTrue("Expected import stream to open", openedLatch.await(3, TimeUnit.SECONDS))

            viewModel.cancelImport()
            releaseLatch.countDown()
            advanceUntilIdle()

            assertEquals(ExtensionImportUiState.Idle, viewModel.uiState.value)
            assertTrue(
                "Cancellation must not record ImportRun failure",
                recordedEvents.filterIsInstance<ImportRun>().isEmpty(),
            )
        }
}
