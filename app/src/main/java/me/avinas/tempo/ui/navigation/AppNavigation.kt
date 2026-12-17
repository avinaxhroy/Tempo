package me.avinas.tempo.ui.navigation

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.desktop.DesktopLinkScreen
import me.avinas.tempo.ui.home.HomeScreen
import me.avinas.tempo.ui.lastfm.LastFmImportScreen
import me.avinas.tempo.ui.settings.BackgroundProtectionScreen
import me.avinas.tempo.ui.settings.BackupRestoreScreen
import me.avinas.tempo.ui.settings.EnrichmentReportScreen
import me.avinas.tempo.ui.settings.ExtensionImportScreen
import me.avinas.tempo.ui.settings.SettingsScreen
import me.avinas.tempo.ui.settings.SupportedAppsScreen
import me.avinas.tempo.ui.settings.YourDataScreen
import me.avinas.tempo.ui.spotlight.SpotlightScreen

/**
 * Safe navigate that prevents double-click / rapid-tap navigation.
 * Only navigates if the current back stack entry is in RESUMED state
 * (i.e., not already navigating away).
 */
private fun NavHostController.safeNavigate(route: String) {
    if (currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
        navigate(route)
    }
}

sealed class Screen(
    val route: String,
) {
    object Home : Screen("home")

    object Stats : Screen("stats")

    object Patterns : Screen("patterns")

    object History : Screen("history")

    object Settings : Screen("settings")

    object Spotlight : Screen("spotlight?timeRange={timeRange}&directLaunch={directLaunch}") {
        fun createRoute(
            timeRange: String? = null,
            directLaunch: Boolean = false,
        ): String {
            val params = mutableListOf<String>()
            if (timeRange != null) params.add("timeRange=$timeRange")
            if (directLaunch) params.add("directLaunch=true")
            return if (params.isEmpty()) "spotlight" else "spotlight?${params.joinToString("&")}"
        }
    }

    object SongDetails : Screen("song_details/{trackId}") {
        fun createRoute(trackId: Long) = "song_details/$trackId"
    }

    // Artist details now supports both ID-based (preferred) and name-based (fallback) navigation
    object ArtistDetails : Screen("artist_details/{artistId}?artistName={artistName}") {
        fun createRouteById(artistId: Long) = "artist_details/$artistId"

        fun createRouteByName(artistName: String) = "artist_details/0?artistName=${android.net.Uri.encode(artistName)}"

        // Legacy method for backwards compatibility
        fun createRoute(artistName: String) = createRouteByName(artistName)
    }

    object ArtistAllSongs : Screen("artist_all_songs/{artistId}?artistName={artistName}&timeRange={timeRange}") {
        fun createRoute(
            artistId: Long,
            artistName: String? = null,
            timeRange: me.avinas.tempo.data.stats.TimeRange = me.avinas.tempo.data.stats.TimeRange.ALL_TIME,
        ): String {
            val encodedName = artistName?.let { android.net.Uri.encode(it) } ?: ""
            return "artist_all_songs/$artistId?artistName=$encodedName&timeRange=${timeRange.name}"
        }
    }

    object AlbumDetails : Screen("album_details/{albumId}") {
        fun createRoute(albumId: Long) = "album_details/$albumId"
    }

    object Insights : Screen("insights")

    data object BackupRestore : Screen("backup_restore")

    data object SupportedApps : Screen("supported_apps")

    data object BackgroundProtection : Screen("background_protection")

    data object LastFmImport : Screen("lastfm_import")

    data object ListenBrainzImport : Screen("listenbrainz_import")

    data object SpotifyJsonImport : Screen("spotify_json_import")

    data object DeezerImport : Screen("deezer_import")

    data object AppleMusicImport : Screen("apple_music_import")

    data object YouTubeMusicImport : Screen("youtube_music_import")

    data object MusicoletImport : Screen("musicolet_import")

    data object ExtensionImport : Screen("extension_import")

    data object DesktopLink : Screen("desktop_link")

    data object EnrichmentReport : Screen("enrichment_report")

    data object YourData : Screen("your_data")

    object ShareCanvas : Screen("share_canvas/{initialCardId}") {
        fun createRoute(initialCardId: String) = "share_canvas/$initialCardId"

        fun createRouteEmpty() = "share_canvas/_empty_"
    }

    object Profile : Screen("profile")

    object TodaysOverview : Screen("todays_overview")
}

/**
 * One motion language for every screen change, in the same 8%-drift-plus-fade dialect onboarding
 * uses (see TempoApp). NavHost's stock transition is a flat 700ms crossfade: slow enough to feel
 * like lag, and directionless, so pushing into a detail screen read the same as backing out of it.
 *
 * A push drifts the incoming screen in from the end while the screen underneath recedes half as
 * far and fades — depth without the full-width pager slide that fought each screen's own entrance.
 * Popping mirrors it, so back always unwinds the way it came.
 *
 * Bottom tabs are lateral, not hierarchical: a fade-through (old out fast, new in behind it) keeps
 * tab switches from implying a depth they don't have. System animator scale is left to Compose,
 * which already collapses these to instant when the user turns animations off.
 */
private val TAB_ROUTES = setOf(Screen.Home.route, Screen.Stats.route, Screen.History.route)

private const val DRIFT_IN = 0.08f
private const val DRIFT_RECEDE = 0.04f
private const val OPEN_MS = 300
private const val CLOSE_MS = 240
private const val TAB_FADE_MS = 210
private const val TAB_CUT_MS = 90

private fun NavBackStackEntry?.isTabRoute(): Boolean = this?.destination?.route?.let(TAB_ROUTES::contains) == true

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.isTabRoute() && targetState.isTabRoute()

private val screenEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (isTabSwitch()) {
        fadeIn(tween(TAB_FADE_MS, delayMillis = TAB_CUT_MS))
    } else {
        slideInHorizontally(tween(OPEN_MS, easing = FastOutSlowInEasing)) { (it * DRIFT_IN).toInt() } +
            fadeIn(tween(OPEN_MS, easing = FastOutSlowInEasing))
    }
}

private val screenExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (isTabSwitch()) {
        fadeOut(tween(TAB_CUT_MS))
    } else {
        slideOutHorizontally(tween(CLOSE_MS, easing = FastOutSlowInEasing)) { -(it * DRIFT_RECEDE).toInt() } +
            fadeOut(tween(CLOSE_MS))
    }
}

private val screenPopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (isTabSwitch()) {
        fadeIn(tween(TAB_FADE_MS, delayMillis = TAB_CUT_MS))
    } else {
        slideInHorizontally(tween(OPEN_MS, easing = FastOutSlowInEasing)) { -(it * DRIFT_RECEDE).toInt() } +
            fadeIn(tween(OPEN_MS, easing = FastOutSlowInEasing))
    }
}

private val screenPopExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (isTabSwitch()) {
        fadeOut(tween(TAB_CUT_MS))
    } else {
        slideOutHorizontally(tween(CLOSE_MS, easing = FastOutSlowInEasing)) { (it * DRIFT_IN).toInt() } +
            fadeOut(tween(CLOSE_MS))
    }
}

private val screenPredictivePopEnter:
    AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { swipeEdge ->
        if (isTabSwitch()) {
            fadeIn(tween(TAB_FADE_MS, delayMillis = TAB_CUT_MS))
        } else {
            val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
            slideInHorizontally(tween(OPEN_MS, easing = FastOutSlowInEasing)) { -direction * (it * DRIFT_RECEDE).toInt() } +
                fadeIn(tween(OPEN_MS, easing = FastOutSlowInEasing))
        }
    }

private val screenPredictivePopExit:
    AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { swipeEdge ->
        if (isTabSwitch()) {
            fadeOut(tween(TAB_CUT_MS))
        } else {
            val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
            slideOutHorizontally(tween(CLOSE_MS, easing = FastOutSlowInEasing)) { direction * (it * DRIFT_IN).toInt() } +
                fadeOut(tween(CLOSE_MS))
        }
    }

@Composable
fun AppNavigation(
    walkthroughController: me.avinas.tempo.ui.components.WalkthroughController,
    onResetToOnboarding: () -> Unit,
    navigationTrigger: String? = null,
    onNavigationTriggerConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val currentDestination = navBackStackEntry?.destination
    var pendingStatsTimeRange by remember { mutableStateOf<me.avinas.tempo.data.stats.TimeRange?>(null) }

    androidx.compose.runtime.LaunchedEffect(navigationTrigger) {
        if (navigationTrigger == null) return@LaunchedEffect
        if (navigationTrigger == "profile_challenges") {
            navController.navigate(Screen.Profile.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        } else if (navigationTrigger == "background_protection") {
            navController.navigate(Screen.BackgroundProtection.route)
        } else if (navigationTrigger == "spotlight" || navigationTrigger.startsWith("spotlight:")) {
            val timeRange = navigationTrigger.removePrefix("spotlight:")
                .takeIf { navigationTrigger.startsWith("spotlight:") && it.isNotBlank() }
            navController.navigate(Screen.Spotlight.createRoute(timeRange = timeRange, directLaunch = false))
        }
        onNavigationTriggerConsumed()
    }

    // Dismiss active walkthrough on route changes.
    androidx.compose.runtime.LaunchedEffect(currentRoute) {
        if (currentRoute != null) {
            walkthroughController.dismissCurrent()
        }
    }

    val showBottomBar =
        currentRoute in
            listOf(
                Screen.Home.route,
                Screen.Stats.route,
                Screen.History.route,
                Screen.Profile.route,
            )

    me.avinas.tempo.ui.components.DeepOceanBackground {
        me.avinas.tempo.ui.components.WalkthroughOverlay(
            controller = walkthroughController,
        ) {
            val navBackdropState = rememberFrostedBackdropState()
            Box(modifier = Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = Screen.Home.route,
                    modifier = Modifier
                        .fillMaxSize()
                        .frostedBackdropSource(navBackdropState, enabled = showBottomBar),
                    enterTransition = screenEnter,
                    exitTransition = screenExit,
                    popEnterTransition = screenPopEnter,
                    popExitTransition = screenPopExit,
                    predictivePopEnterTransition = screenPredictivePopEnter,
                    predictivePopExitTransition = screenPredictivePopExit,
                ) {
                    composable(Screen.Home.route) {
                        me.avinas.tempo.ui.home.HomeScreen(
                            onNavigateToStats = {
                                navController.navigate(Screen.Stats.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToHistory = {
                                navController.navigate(Screen.History.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                            onNavigateToTrack = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onNavigateToArtist = { artistIdentifier ->
                                if (artistIdentifier.startsWith("id:")) {
                                    val artistId = artistIdentifier.removePrefix("id:").toLongOrNull()
                                    if (artistId != null && artistId > 0) {
                                        navController.safeNavigate(Screen.ArtistDetails.createRouteById(artistId))
                                    }
                                } else {
                                    navController.safeNavigate(Screen.ArtistDetails.createRouteByName(artistIdentifier))
                                }
                            },
                            onNavigateToSpotlight = { timeRange, directLaunch ->
                                val route = Screen.Spotlight.createRoute(timeRange?.name, directLaunch)
                                navController.navigate(route)
                            },
                            onNavigateToSupportedApps = { navController.navigate(Screen.SupportedApps.route) },
                            onNavigateToProfile = {
                                navController.navigate(Screen.Profile.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToTodaysOverview = { navController.safeNavigate(Screen.TodaysOverview.route) },
                            onNavigateToPatterns = { navController.safeNavigate(Screen.Patterns.route) },
                        )
                    }

                    composable(Screen.Patterns.route) {
                        me.avinas.tempo.ui.patterns.PatternsScreen(
                            onBack = { navController.popBackStack() },
                            onNavigateToSupportedApps = { navController.navigate(Screen.SupportedApps.route) },
                        )
                    }

                    composable(Screen.TodaysOverview.route) {
                        me.avinas.tempo.ui.home.components.TodaysOverviewScreen(
                            onNavigateBack = { navController.popBackStack() },
                            onViewAllStats = {
                                pendingStatsTimeRange = me.avinas.tempo.data.stats.TimeRange.TODAY
                                navController.navigate(Screen.Stats.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                    launchSingleTop = true
                                    restoreState = false
                                }
                            },
                            onViewAllTimeStats = {
                                pendingStatsTimeRange = me.avinas.tempo.data.stats.TimeRange.ALL_TIME
                                navController.navigate(Screen.Stats.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                    launchSingleTop = true
                                    restoreState = false
                                }
                            },
                            onNavigateToTrack = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onNavigateToArtist = { artistIdentifier ->
                                if (artistIdentifier.startsWith("id:")) {
                                    val artistId = artistIdentifier.removePrefix("id:").toLongOrNull()
                                    if (artistId != null && artistId > 0) {
                                        navController.safeNavigate(Screen.ArtistDetails.createRouteById(artistId))
                                    }
                                } else {
                                    navController.safeNavigate(Screen.ArtistDetails.createRouteByName(artistIdentifier))
                                }
                            },
                        )
                    }

                    composable(Screen.Stats.route) {
                        val navigationViewModel: me.avinas.tempo.ui.navigation.NavigationViewModel = hiltViewModel()

                        me.avinas.tempo.ui.stats.StatsScreen(
                            pendingTimeRange = pendingStatsTimeRange,
                            onPendingTimeRangeConsumed = { pendingStatsTimeRange = null },
                            onNavigateToTrack = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onNavigateToArtist = { artistIdentifier ->
                                if (artistIdentifier.startsWith("id:")) {
                                    val artistId = artistIdentifier.removePrefix("id:").toLongOrNull()
                                    if (artistId != null && artistId > 0) {
                                        navController.safeNavigate(Screen.ArtistDetails.createRouteById(artistId))
                                    }
                                } else {
                                    navController.safeNavigate(Screen.ArtistDetails.createRouteByName(artistIdentifier))
                                }
                            },
                            onNavigateToAlbum = { albumTitle, artistName ->
                                val albumId = navigationViewModel.getAlbumIdByTitleAndArtist(albumTitle, artistName)
                                if (albumId != null) {
                                    navController.safeNavigate(Screen.AlbumDetails.createRoute(albumId))
                                    true
                                } else {
                                    false
                                }
                            },
                            onNavigateToSupportedApps = { navController.navigate(Screen.SupportedApps.route) },
                        )
                    }

                    composable(Screen.History.route) {
                        me.avinas.tempo.ui.history.HistoryScreen(
                            onNavigateToTrack = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                        )
                    }

                    composable(Screen.Settings.route) {
                        SettingsScreen(
                            onNavigateBack = { navController.popBackStack() },
                            onNavigateToOnboarding = onResetToOnboarding,
                            onNavigateToBackup = { navController.navigate(Screen.BackupRestore.route) },
                            onNavigateToSupportedApps = { navController.navigate(Screen.SupportedApps.route) },
                            onNavigateToBackgroundProtection = { navController.navigate(Screen.BackgroundProtection.route) },
                            onNavigateToLastFmImport = { navController.navigate(Screen.LastFmImport.route) },
                            onNavigateToListenBrainzImport = { navController.navigate(Screen.ListenBrainzImport.route) },
                            onNavigateToSpotifyJsonImport = { navController.navigate(Screen.SpotifyJsonImport.route) },
                            onNavigateToDeezerImport = { navController.navigate(Screen.DeezerImport.route) },
                            onNavigateToAppleMusicImport = { navController.navigate(Screen.AppleMusicImport.route) },
                            onNavigateToYouTubeMusicImport = { navController.navigate(Screen.YouTubeMusicImport.route) },
                            onNavigateToMusicoletImport = { navController.navigate(Screen.MusicoletImport.route) },
                            onNavigateToExtensionImport = { navController.navigate(Screen.ExtensionImport.route) },
                            onNavigateToDesktop = { navController.navigate(Screen.DesktopLink.route) },
                            onNavigateToEnrichmentReport = { navController.navigate(Screen.EnrichmentReport.route) },
                            onNavigateToYourData = { navController.navigate(Screen.YourData.route) },
                        )
                    }

                    composable(Screen.BackupRestore.route) {
                        BackupRestoreScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.SupportedApps.route) {
                        SupportedAppsScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.BackgroundProtection.route) {
                        BackgroundProtectionScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.LastFmImport.route) {
                        LastFmImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.ListenBrainzImport.route) {
                        me.avinas.tempo.ui.listenbrainz.ListenBrainzImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.SpotifyJsonImport.route) {
                        me.avinas.tempo.ui.spotify.SpotifyJsonImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.DeezerImport.route) {
                        me.avinas.tempo.ui.deezer.DeezerImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.AppleMusicImport.route) {
                        me.avinas.tempo.ui.applemusic.AppleMusicImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.YouTubeMusicImport.route) {
                        me.avinas.tempo.ui.youtube.YouTubeMusicImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.MusicoletImport.route) {
                        me.avinas.tempo.ui.musicolet.MusicoletImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.ExtensionImport.route) {
                        ExtensionImportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.DesktopLink.route) {
                        DesktopLinkScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.EnrichmentReport.route) {
                        EnrichmentReportScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.YourData.route) {
                        YourDataScreen(onNavigateBack = { navController.popBackStack() })
                    }

                    composable(
                        route = Screen.Spotlight.route,
                        arguments =
                            listOf(
                                androidx.navigation.navArgument("timeRange") {
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                                androidx.navigation.navArgument("directLaunch") {
                                    type = androidx.navigation.NavType.BoolType
                                    defaultValue = false
                                },
                            ),
                    ) { backStackEntry ->
                        val timeRangeString = backStackEntry.arguments?.getString("timeRange")
                        val directLaunch = backStackEntry.arguments?.getBoolean("directLaunch") ?: false
                        val initialTimeRange =
                            when (timeRangeString) {
                                "THIS_WEEK" -> me.avinas.tempo.data.stats.TimeRange.THIS_WEEK
                                "THIS_MONTH" -> me.avinas.tempo.data.stats.TimeRange.THIS_MONTH
                                "THIS_YEAR" -> me.avinas.tempo.data.stats.TimeRange.THIS_YEAR
                                "ALL_TIME" -> me.avinas.tempo.data.stats.TimeRange.ALL_TIME
                                else -> null
                            }

                        me.avinas.tempo.ui.spotlight.SpotlightScreen(
                            navController = navController,
                            initialTimeRange = initialTimeRange,
                            directLaunch = directLaunch,
                        )
                    }

                    composable(
                        route = Screen.SongDetails.route,
                        arguments = listOf(androidx.navigation.navArgument("trackId") { type = androidx.navigation.NavType.LongType }),
                    ) { backStackEntry ->
                        val trackId = backStackEntry.arguments?.getLong("trackId") ?: return@composable
                        val scope = rememberCoroutineScope()
                        val navigationViewModel: me.avinas.tempo.ui.navigation.NavigationViewModel = hiltViewModel()

                        me.avinas.tempo.ui.details.SongDetailsScreen(
                            trackId = trackId,
                            onNavigateBack = { navController.popBackStack() },
                            onNavigateToArtist = { artistIdentifier ->
                                if (artistIdentifier.startsWith("id:")) {
                                    val artistId = artistIdentifier.removePrefix("id:").toLongOrNull()
                                    if (artistId != null && artistId > 0) {
                                        navController.safeNavigate(Screen.ArtistDetails.createRouteById(artistId))
                                    }
                                } else {
                                    navController.safeNavigate(Screen.ArtistDetails.createRouteByName(artistIdentifier))
                                }
                            },
                            onNavigateToAlbum = { albumTitle, artistName ->
                                scope.launch {
                                    val albumId = navigationViewModel.getAlbumIdByTitleAndArtist(albumTitle, artistName)
                                    if (albumId != null) {
                                        navController.safeNavigate(Screen.AlbumDetails.createRoute(albumId))
                                    }
                                }
                            },
                        )
                    }

                    composable(
                        route = Screen.ArtistDetails.route,
                        arguments =
                            listOf(
                                androidx.navigation.navArgument("artistId") {
                                    type = androidx.navigation.NavType.LongType
                                    defaultValue = 0L
                                },
                                androidx.navigation.navArgument("artistName") {
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                            ),
                    ) { backStackEntry ->
                        val artistId = backStackEntry.arguments?.getLong("artistId") ?: 0L
                        // Navigation already percent-decodes query arguments. A second
                        // java.net.URLDecoder pass corrupts literal '+' into spaces.
                        val artistName = backStackEntry.arguments?.getString("artistName")
                        val scope = rememberCoroutineScope()
                        val navigationViewModel: me.avinas.tempo.ui.navigation.NavigationViewModel = hiltViewModel()
                        val artistDetailsViewModel: me.avinas.tempo.ui.details.ArtistDetailsViewModel = hiltViewModel()
                        val libraryEdited by backStackEntry.savedStateHandle
                            .getStateFlow("artist_library_edited", false)
                            .collectAsState()
                        LaunchedEffect(libraryEdited) {
                            if (libraryEdited) {
                                backStackEntry.savedStateHandle["artist_library_edited"] = false
                                artistDetailsViewModel.reloadCurrentArtistAfterLibraryEdit()
                            }
                        }
                        val navigateToAlbum: (String, String) -> Unit = { albumTitle, artistNameArg ->
                            scope.launch {
                                val albumId = navigationViewModel.getAlbumIdByTitleAndArtist(albumTitle, artistNameArg)
                                if (albumId != null) {
                                    navController.safeNavigate(Screen.AlbumDetails.createRoute(albumId))
                                }
                            }
                        }
                        val navigateToAllSongs: (Long, String, me.avinas.tempo.data.stats.TimeRange) -> Unit = { id, name, range ->
                            navController.safeNavigate(Screen.ArtistAllSongs.createRoute(id, name, range))
                        }

                        if (artistId > 0) {
                            me.avinas.tempo.ui.details.ArtistDetailsScreen(
                                artistId = artistId,
                                artistName = null,
                                onNavigateBack = { navController.popBackStack() },
                                onNavigateToSong = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                                onNavigateToAlbum = navigateToAlbum,
                                onNavigateToAllSongs = navigateToAllSongs,
                                viewModel = artistDetailsViewModel,
                            )
                        } else if (artistName != null) {
                            me.avinas.tempo.ui.details.ArtistDetailsScreen(
                                artistId = null,
                                artistName = artistName,
                                onNavigateBack = { navController.popBackStack() },
                                onNavigateToSong = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                                onNavigateToAlbum = navigateToAlbum,
                                onNavigateToAllSongs = navigateToAllSongs,
                                viewModel = artistDetailsViewModel,
                            )
                        } else {
                            navController.popBackStack()
                        }
                    }

                    composable(
                        route = Screen.ArtistAllSongs.route,
                        arguments =
                            listOf(
                                androidx.navigation.navArgument("artistId") {
                                    type = androidx.navigation.NavType.LongType
                                    defaultValue = 0L
                                },
                                androidx.navigation.navArgument("artistName") {
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                                androidx.navigation.navArgument("timeRange") {
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                            ),
                    ) {
                        me.avinas.tempo.ui.details.ArtistAllSongsScreen(
                            onNavigateBack = { navController.popBackStack() },
                            onNavigateToSong = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onArtistDeleted = { navController.popBackStack(Screen.ArtistDetails.route, inclusive = true) },
                            onLibraryEdited = {
                                navController.previousBackStackEntry
                                    ?.savedStateHandle
                                    ?.set("artist_library_edited", true)
                            },
                        )
                    }

                    composable(
                        route = Screen.AlbumDetails.route,
                        arguments = listOf(androidx.navigation.navArgument("albumId") { type = androidx.navigation.NavType.LongType }),
                    ) { backStackEntry ->
                        val albumId = backStackEntry.arguments?.getLong("albumId") ?: return@composable
                        me.avinas.tempo.ui.details.AlbumDetailsScreen(
                            albumId = albumId,
                            onNavigateBack = { navController.popBackStack() },
                            onNavigateToSong = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onNavigateToArtist = { artistId -> navController.safeNavigate(Screen.ArtistDetails.createRouteById(artistId)) },
                            onNavigateToAlbum = { targetAlbumId ->
                                navController.popBackStack()
                                navController.safeNavigate(Screen.AlbumDetails.createRoute(targetAlbumId))
                            },
                        )
                    }

                    composable(
                        route = Screen.ShareCanvas.route,
                        arguments =
                            listOf(
                                androidx.navigation.navArgument("initialCardId") {
                                    type = androidx.navigation.NavType.StringType
                                },
                            ),
                    ) { backStackEntry ->
                        val initialCardId = backStackEntry.arguments?.getString("initialCardId")
                        me.avinas.tempo.ui.spotlight.canvas.ShareCanvasScreen(
                            initialCardId = initialCardId,
                            onClose = { navController.popBackStack() },
                        )
                    }

                    composable(Screen.Profile.route) {
                        me.avinas.tempo.ui.profile.ProfileScreen(
                            onBack = null,
                            onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                            onNavigateToSong = { trackId -> navController.safeNavigate(Screen.SongDetails.createRoute(trackId)) },
                            onNavigateToArtist = { artist -> navController.safeNavigate(Screen.ArtistDetails.createRouteByName(artist)) },
                        )
                    }
                }

                // Tab screens scroll edge to edge; this strip keeps their content out of the
                // status bar so the clock never sits on top of a list row.
                if (showBottomBar) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
                            .background(me.avinas.tempo.ui.theme.Tempo.colors.bg)
                    )
                }

                // The bar belongs to the tabbed shell, so it leaves and returns with the screen
                // instead of vanishing on the same frame a detail screen starts to open.
                androidx.compose.runtime.CompositionLocalProvider(LocalFrostedBackdrop provides navBackdropState) {
                    AnimatedVisibility(
                        visible = showBottomBar,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn(tween(220, delayMillis = 40, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(220, delayMillis = 40, easing = FastOutSlowInEasing)) { it },
                        exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                            slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it },
                    ) {
                        me.avinas.tempo.ui.navigation.TempoBottomNavigation(
                            currentDestination = currentDestination,
                            onNavigateToHome = {
                                navController.navigate(Screen.Home.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToStats = {
                                navController.navigate(Screen.Stats.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToHistory = {
                                navController.navigate(Screen.History.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToProfile = {
                                navController.navigate(Screen.Profile.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
