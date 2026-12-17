package me.avinas.tempo.ui.profile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.Settings
import java.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.stats.GamificationEngine
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Full-screen Roborazzi screenshot suite for ProfileScreenContent across normal quests,
 * streak-risk + error banner, Trophy Room grid, and BadgeDetailsOverlay.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ProfileScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "profile_screen_capture"

    private fun sampleBadges(): List<Badge> =
        listOf(
            Badge(
                badgeId = "first_play",
                name = "First Note",
                description = "Track your very first play",
                iconName = "music_note",
                category = "MILESTONE",
                earnedAt = 1_760_000_000_000L,
                progress = 1,
                maxProgress = 1,
                isEarned = true,
                stars = 1,
                isAcknowledged = true,
            ),
            Badge(
                badgeId = "plays_1000",
                name = "Thousandfold",
                description = "Reach milestone play counts",
                iconName = "album",
                category = "MILESTONE",
                earnedAt = 1_762_000_000_000L,
                progress = 2_480,
                maxProgress = 3_000,
                isEarned = true,
                stars = 2,
                isAcknowledged = true,
            ),
            Badge(
                badgeId = "night_owl",
                name = "Night Owl",
                description = "Late-night listening sessions after midnight",
                iconName = "nights_stay",
                category = "ENGAGEMENT",
                earnedAt = 1_761_000_000_000L,
                progress = 180,
                maxProgress = 250,
                isEarned = true,
                stars = 3,
                isAcknowledged = true,
            ),
            Badge(
                badgeId = "level_100",
                name = "Centurion",
                description = "Ascend through listener levels",
                iconName = "military_tech",
                category = "LEVEL",
                earnedAt = 1_763_000_000_000L,
                progress = 100,
                maxProgress = 100,
                isEarned = true,
                stars = 5,
                isAcknowledged = true,
            ),
            Badge(
                badgeId = "streak_30",
                name = "Monthly Rhythm",
                description = "Keep a daily listening streak going",
                iconName = "local_fire_department",
                category = "STREAK",
                earnedAt = 0L,
                progress = 23,
                maxProgress = 30,
                isEarned = false,
                stars = 0,
                isAcknowledged = false,
            ),
            Badge(
                badgeId = "artists_50",
                name = "Curator",
                description = "Discover a wide range of unique artists",
                iconName = "explore",
                category = "DISCOVERY",
                earnedAt = 0L,
                progress = 34,
                maxProgress = 50,
                isEarned = false,
                stars = 0,
                isAcknowledged = false,
            ),
        )

    private fun sampleChallenges(): List<DailyChallenge> =
        listOf(
            DailyChallenge(
                id = 1L,
                challengeId = "volume_songs_15",
                date = "2026-12-04",
                title = "Spin 15 Tracks",
                description = "Complete at least 80% of 15 tracks today.",
                xpReward = 45,
                targetValue = 15,
                currentProgress = 11,
                isCompleted = false,
                category = "VOLUME",
                difficulty = "MEDIUM",
            ),
            DailyChallenge(
                id = 2L,
                challengeId = "variety_artists_5",
                date = "2026-12-04",
                title = "Five Voices",
                description = "Listen to 5 distinct artists in today's rotation.",
                xpReward = 35,
                targetValue = 5,
                currentProgress = 5,
                isCompleted = true,
                category = "VARIETY",
                difficulty = "EASY",
            ),
            DailyChallenge(
                id = 3L,
                challengeId = "discovery_genres_3",
                date = "2026-12-04",
                title = "Genre Hopping",
                description = "Explore 3 different genres before midnight.",
                xpReward = 60,
                targetValue = 3,
                currentProgress = 1,
                isCompleted = false,
                category = "DISCOVERY",
                difficulty = "HARD",
            ),
        )

    private fun baseUiState(
        streakAtRisk: Boolean = false,
        error: String? = null,
        profileImagePath: String? = null,
    ): ProfileUiState {
        val badges = sampleBadges()
        val challenges = sampleChallenges()
        val xpFor24 = GamificationEngine.cumulativeXpForLevel(24)
        val xpFor25 = GamificationEngine.cumulativeXpForLevel(25)
        val currentXp = xpFor24 + ((xpFor25 - xpFor24) * 0.64f).toLong()
        return ProfileUiState(
            isLoading = false,
            isRefreshing = false,
            error = error,
            userLevel =
                UserLevel(
                    totalXp = currentXp,
                    currentLevel = 24,
                    xpForCurrentLevel = xpFor24,
                    xpForNextLevel = xpFor25,
                    currentStreak = 14,
                    longestStreak = 29,
                    lastStreakDate = "2026-12-04",
                ),
            userTitle = "Music Enthusiast",
            userName = "Avinash",
            profileImagePath = profileImagePath,
            allBadges = badges,
            challenges = challenges,
            selectedCategory = null,
            challengeXpTotal = challenges.sumOf { it.xpReward },
            streakDurationMinutes = if (streakAtRisk) 165L else Long.MAX_VALUE,
            streakTimeRemaining = if (streakAtRisk) "2h 45m" else "",
            filteredBadges = badges,
            earnedCount = badges.count { it.isEarned },
            totalCount = badges.size,
            categories = ProfileUiState.sortCategories(badges.map { it.category }.distinct()),
            streakAtRisk = streakAtRisk,
            almostUnlockedBadges = ProfileUiState.computeAlmostUnlockedBadges(badges),
            totalStars = ProfileUiState.computeTotalStars(badges),
            maxPossibleStars = ProfileUiState.computeMaxPossibleStars(badges),
        )
    }

    private fun capture(
        filename: String,
        uiState: ProfileUiState,
        initialTab: Int = 0,
        initialSelectedBadge: Badge? = null,
        initialFirstVisibleItemIndex: Int = 0,
        initialFirstVisibleItemScrollOffset: Int = 0,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            compose.setContent {
                TempoTheme {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .testTag(tag),
                    ) {
                        ProfileScreenContent(
                            uiState = uiState,
                            onBack = {},
                            onNavigateToSettings = {},
                            onRefresh = {},
                            onRetry = {},
                            onDismissError = {},
                            onCategorySelected = {},
                            onBadgeStatusFilterSelected = {},
                            onUpdateUserName = {},
                            onChangePhoto = {},
                            onRemovePhoto = {},
                            onDismissLevelUp = {},
                            onAcknowledgeBadges = {},
                            initialTab = initialTab,
                            initialSelectedBadge = initialSelectedBadge,
                            initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
                            initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
                        )
                    }
                }
            }
            compose.waitForIdle()
            if (uiState.profileImagePath != null) {
                repeat(4) {
                    Thread.sleep(250)
                    compose.mainClock.advanceTimeBy(600)
                    compose.waitForIdle()
                }
            }
            if (initialSelectedBadge != null) {
                captureScreenRoboImage("build/outputs/roborazzi/$filename")
            } else {
                compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/$filename")
            }
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun questsNormal() {
        capture("profile_quests_normal.png", baseUiState())
    }

    @Test
    fun questsWithCoverArtAtmosphere() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = File(context.cacheDir, "test_profile_cover.png")
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint =
            Paint().apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        128f,
                        128f,
                        intArrayOf(0xFF9E5A72.toInt(), 0xFF3E2A3D.toInt(), 0xFF1F3835.toInt()),
                        null,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, 128f, 128f, paint)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        capture(
            "profile_quests_atmosphere.png",
            baseUiState(profileImagePath = "file://${file.absolutePath}"),
        )
    }

    @Test
    fun questsStreakRiskAndError() {
        capture(
            "profile_quests_streak_risk_error.png",
            baseUiState(
                streakAtRisk = true,
                error = "Could not sync daily quests. Pull down or retry.",
            ),
        )
    }

    @Test
    fun badgesGrid() {
        capture("profile_badges_grid.png", baseUiState(), initialTab = 1)
    }

    @Test
    fun badgesGridScrolled() {
        capture(
            "profile_badges_scrolled.png",
            baseUiState(),
            initialTab = 1,
            initialFirstVisibleItemIndex = 2,
            initialFirstVisibleItemScrollOffset = 500,
        )
    }

    @Test
    fun badgeDetailsOverlayDarkTint() {
        val badges = sampleBadges()
        val nightOwl = badges.first { it.badgeId == "night_owl" }
        capture(
            "profile_badge_details_overlay.png",
            baseUiState(),
            initialTab = 1,
            initialSelectedBadge = nightOwl,
        )
    }

    private fun linerState(gamified: Boolean = true) = baseUiState().copy(
        monthActiveDays = (1..java.time.LocalDate.now().dayOfMonth).filter { it % 5 != 0 }.map { java.time.LocalDate.now().withDayOfMonth(it) }.toSet(),
        allTimeListeningMs = 368L * 3_600_000,
        allTimeArtists = 412,
        allTimeTracks = 2_380,
        listeningSince = 1_710_000_000_000L,
        gamificationEnabled = gamified,
    )

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xxhdpi")
    fun linerYouFull() {
        capture("liner_you_full.png", linerState())
    }

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xxhdpi")
    fun linerYouGamificationOff() {
        capture("liner_you_gamification_off.png", linerState(gamified = false))
    }

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xxhdpi")
    fun linerTrophyRoom() {
        capture("liner_trophy_room.png", linerState(), initialTab = 1)
    }

    private fun localCover(name: String, colors: IntArray): String {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = File(context.cacheDir, "$name.png")
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 128f, 128f, colors, null, Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, 128f, 128f, paint)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "file://${file.absolutePath}"
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun linerYouWithPhotoAtmosphere() {
        val photo = localCover("liner_photo", intArrayOf(0xFFF2D7C9.toInt(), 0xFF8C5A3C.toInt(), 0xFF3B2A22.toInt()))
        capture("liner_you_photo.png", linerState().copy(profileImagePath = photo))
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun linerYouWithVividPhoto() {
        val photo = localCover("liner_photo_vivid", intArrayOf(0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt()))
        capture("liner_you_photo_vivid.png", linerState().copy(profileImagePath = photo), initialFirstVisibleItemIndex = 3)
    }
}
