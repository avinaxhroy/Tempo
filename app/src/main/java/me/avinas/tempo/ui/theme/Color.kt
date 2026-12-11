package me.avinas.tempo.ui.theme

import androidx.compose.ui.graphics.Color

// ──────────────────────────────────────────────────────────────
// App color palette: Dusty Rose anchor, neutral dark surfaces, accent tokens.
// ──────────────────────────────────────────────────────────────

// Studio surfaces
val TempoDarkBackground: Color get() = TempoTokens.colors.bg
val TempoDarkSurface: Color get() = TempoTokens.colors.surface1
val TempoDarkSurfaceElevated: Color get() = TempoTokens.colors.surface2
val TempoDarkSurfaceSunken: Color get() = TempoTokens.colors.sunken
// Spotlight recap sheet: a value step above the dimmed app, with the faintest
// green cast so the mint rim reads as light on ink rather than a teal wash.
val RecapSheetBase = Color(0xFF0A1312)

val TempoPrimary: Color get() = TempoTokens.colors.accent
val TempoSecondary: Color get() = TempoTokens.colors.accentMuted
val TempoAccent: Color get() = TempoTokens.colors.accent
val TempoAccentBright: Color get() = TempoTokens.colors.accent
val TempoPrimaryMuted: Color get() = TempoTokens.colors.accentMuted
val TempoPrimaryDeep: Color get() = TempoTokens.colors.accentDeep
val TempoPrimaryDim: Color get() = TempoTokens.colors.accentMuted
val TempoError = Color(0xFFF43F5E)
val TempoErrorAlt = Color(0xFFEF4444)
val TempoErrorSoft = Color(0xFFFCA5A5)
val TempoErrorDeep = Color(0xFFB91C1C)
val TempoSuccess = Color(0xFF22C55E)
val TempoSuccessBright = Color(0xFF4ADE80)
val TempoSuccessDeep = Color(0xFF10B981)
val TempoWarning = Color(0xFFF59E0B)
val TempoWarningBright = Color(0xFFFBBF24)
val TempoWarningSoft = Color(0xFFFDBA74)
val TempoInfo = Color(0xFF3B82F6)
val TempoInfoSoft = Color(0xFF93C5FD)
val TempoCyan = Color(0xFF06B6D4)
val TempoSky = Color(0xFF0EA5E9)

val TextPrimary: Color get() = TempoTokens.colors.textPrimary
val TextSecondary: Color get() = TempoTokens.colors.textSecondary
val TextTertiary: Color get() = TempoTokens.colors.textTertiary
val TextQuaternary: Color get() = TempoTokens.colors.textDisabled
val Divider: Color get() = TempoTokens.colors.hairline
val TextOnAccent: Color get() = TempoTokens.colors.onAccent

val StatPlays = TempoError
val StatTime = TempoInfo
val StatTracks: Color get() = TempoTokens.colors.accent
val StatAlbums = TempoWarning

val SpotifyGreen = Color(0xFF1DB954)
val LastFmRed = Color(0xFFFC3C44)
val YouTubeRed = Color(0xFFFF0000)

val GoldPrimary = Color(0xFFFFD700)
val GoldLight = Color(0xFFFBBF24)
val GoldDark = Color(0xFFF59E0B)
val SilverLight = Color(0xFFE2E8F0)
val SilverDark = Color(0xFF94A3B8)
val BronzeLight = Color(0xFFCD7F32)
val BronzeDark = Color(0xFFB45309)

val MeshGradient1: Color get() = TempoTokens.colors.surface2
val MeshGradient2: Color get() = TempoTokens.colors.bg
val MeshGradient3: Color get() = TempoTokens.colors.surface1

// Legacy alias support
val TempoRed: Color get() = TempoTokens.colors.accent
val TempoBackground: Color get() = TempoTokens.colors.bg
val TempoSurface: Color get() = TempoTokens.colors.surface1
val TempoSurfaceElevated: Color get() = TempoTokens.colors.surface2
val TempoSurfaceSunken: Color get() = TempoTokens.colors.sunken
val TempoSurfaceChip: Color get() = TempoTokens.colors.surface1
val TempoSurfacePopup: Color get() = TempoTokens.colors.surface2
val TempoSurfaceCard: Color get() = TempoTokens.colors.surface1
val TempoSurfaceDialog: Color get() = TempoTokens.colors.surface2
val TempoSurfaceRaised: Color get() = TempoTokens.colors.surface3
// Neutral gray tones for solid surface bars and chips
val TempoSurfaceWhiteGray = Color(0xFF4A4F4F)
val TempoSurfaceWhiteGrayChip = Color(0xFF5A5F5F)
val TempoWarningDeep = Color(0xFFD97706)
val TempoSecondaryAlias: Color get() = TempoTokens.colors.accentMuted

val GlassWhite = Color(0x12E6EAEA)
val SubtlerGlass = Color(0x0DE6EAEA)

val NeonRed: Color get() = TempoTokens.colors.accent
val ElectricBlue = Color(0xFF3B82F6)
val GoldenAmber = Color(0xFFF59E0B)

// Expressive accent tokens
val TempoPop: Color get() = TempoTokens.colors.accent
val TempoPopBright: Color get() = TempoTokens.colors.accent
val TempoPopContainer: Color get() = TempoTokens.colors.accentContainer
val OnTempoPopContainer: Color get() = TempoTokens.colors.textPrimary

// Insight card metrics
val InsightMood = Color(0xFF8B5CF6)
val InsightPeakTime = Color(0xFFF59E0B)
val InsightBinge = Color(0xFFEC4899)
val InsightDiscovery = Color(0xFF10B981)
val InsightEnergy = Color(0xFFEF4444)
val InsightDanceability = Color(0xFFA855F7)
val InsightTempo = Color(0xFF06B6D4)
val InsightAcousticness = Color(0xFF22C55E)
val InsightStreak = Color(0xFFF97316)
val InsightGenre = Color(0xFFE11D48)
val InsightEngagement = Color(0xFFDB2777)

val VibeEnergyLow = Color(0xFF1E103C)
val VibeEnergyHigh = Color(0xFF5B21B6)
val VibeValenceLow = Color(0xFF0F172A)
val VibeValenceHigh = Color(0xFF4C1D95)
val LevelRingSweepStart: Color get() = TempoTokens.colors.accentMuted
val LevelRingSweepMid: Color get() = TempoTokens.colors.accent
val LevelRingSweepEnd: Color get() = TempoTokens.colors.accent

// Pill tokens
val PillSurface = Color(0xFFF6FAF8)
val PillBorder = Color(0xFFE2E8F0)
val PillInnerSurface = Color(0xFFF1F5F9)
val PillTextPrimary = Color(0xFF111827)
val PillAccentText = Color(0xFF9F2B56)
val PillAccentSurface = Color(0x149F2B56)

// Calm studio-editorial tokens for Homepage (harmonized with Dusty Rose)
val HomeAccentMuted: Color get() = TempoTokens.colors.accent
val HomeAccentDeep: Color get() = TempoTokens.colors.accentDeep
val HomeSuccessMuted = Color(0xFF7CB898)
val HomeWarningMuted = Color(0xFFD4A36A)

// ──────────────────────────────────────────────────────────────
// Glass system tokens
// ──────────────────────────────────────────────────────────────
val GlassTintTeal: Color get() = TempoTokens.colors.surface1
val GlassTintTealDeep: Color get() = TempoTokens.colors.bg
val GlassFrostSoft = Color(0x0FE6EAEA)
val GlassFrostMedium = Color(0x12E6EAEA)
val GlassFrostStrong = Color(0x1AE6EAEA)
val GlassBorderSoft = Color(0x0FE6EAEA)
val GlassBorderMedium = Color(0x14E6EAEA)
val GlassBorderStrong = Color(0x1FE6EAEA)
val GlassBorderTint: Color get() = TempoTokens.colors.accent.copy(alpha = 0.08f)
val GlassCardOnArt = Color(0x2EE6EAEA)
val GlassHighlightTop = Color(0x0CE6EAEA)
val GlassShadowTeal = Color(0x4D080A0A)

// ──────────────────────────────────────────────────────────────
// G1 · Warm Blush Cream (Default) legacy tokens
// ──────────────────────────────────────────────────────────────
val MachinedGlassInk = Color(0xFF1A1116)
val MachinedGlassInkMuted = Color(0xFF4D3942)
val MachinedGlassAccentInk = Color(0xFF88224A)

// Warm Blush Cream translucent body (paired with balanced hardware backdrop blur)
val MachinedGlassBodyTop = Color(0x8FEADBDE)
val MachinedGlassBodyMid = Color(0x6BD8C8CC)
val MachinedGlassBodyBottom = Color(0x7AE0D0D4)

val MachinedGlassBodyFocusedTop = Color(0xA6F2E4E8)
val MachinedGlassBodyFocusedMid = Color(0x82E3D4D8)
val MachinedGlassBodyFocusedBottom = Color(0x91EBDCE0)

val MachinedGlassDiscTop = Color(0x9EF4E7EA)
val MachinedGlassDiscBottom = Color(0x73D8C8CC)
val MachinedGlassDiscActiveTop = Color(0xCCE6BBD0)
val MachinedGlassDiscActiveBottom = Color(0xB3D49BB5)

// Higher-frost fallback when no backdrop source or API < 31
val MachinedGlassFallbackBodyTop = Color(0xE0EADBDE)
val MachinedGlassFallbackBodyMid = Color(0xD4D8C8CC)
val MachinedGlassFallbackBodyBottom = Color(0xDAE0D0D4)
val MachinedGlassFallbackFocusedTop = Color(0xECF2E4E8)
val MachinedGlassFallbackFocusedMid = Color(0xE0E3D4D8)
val MachinedGlassFallbackFocusedBottom = Color(0xE6EBDCE0)
val MachinedGlassFallbackDiscTop = Color(0xEBF4E7EA)
val MachinedGlassFallbackDiscBottom = Color(0xDCD8C8CC)

val MachinedGlassWellFill = Color(0x1C1C1016)
val MachinedGlassWellFocusedFill = Color(0x261C1016)

// Warm Blush Cream card fallback & live fills
val MachinedGlassCardTop = Color(0xD6EADBDE)
val MachinedGlassCardMid = Color(0xC7D8C8CC)
val MachinedGlassCardBottom = Color(0xCFE0D0D4)

val MachinedGlassCardLiveTop = Color(0x8AEADBDE)
val MachinedGlassCardLiveMid = Color(0x66D8C8CC)
val MachinedGlassCardLiveBottom = Color(0x75E0D0D4)

// Ghost-G1 Frosted Veil (locked badge cards)
val MachinedGlassVeilTop = Color(0x36EADBDE)
val MachinedGlassVeilMid = Color(0x21D8C8CC)
val MachinedGlassVeilBottom = Color(0x2BE0D0D4)

// Machined Dark Plum Active Key (for Warm Blush Cream rails & segmented toggles)
val MachinedObsidianKeyTop = Color(0xF0281B22)
val MachinedObsidianKeyBottom = Color(0xF8170F13)

// High-Contrast Deep-Ink Semantic Tokens for Warm Blush Cream Cards
val MachinedGlassInkSecondary = Color(0xFF3F2E37)
val MachinedGlassCardAccentInk = Color(0xFF88224A)
val MachinedGlassSuccessInk = Color(0xFF145E3E)
val MachinedGlassGoldInk = Color(0xFF854F0A)
val MachinedGlassStarGold = Color(0xFF9E610B)
val MachinedGlassTrack = Color(0x291A1116)
val MachinedGlassWellCardFill = Color(0x221C1016)

// D1 Smoked Obsidian Glass Companion (for locked badge cards)
val SmokedObsidianCardTop = Color(0xA81E2424)
val SmokedObsidianCardMid = Color(0x8A0E1212)
val SmokedObsidianCardBottom = Color(0x98141A1A)

// D1 Elevated Smoked Frosted Glass (Profile challenges, earned badges, tab tray)
val SmokedGlassElevatedTop = Color(0xBC2B3235)
val SmokedGlassElevatedMid = Color(0xA0161B1D)
val SmokedGlassElevatedBottom = Color(0xB01E2427)

// D1 Quiet Recessed Smoked Glass (locked badge cards)
val SmokedGlassQuietTop = Color(0x8A15191B)
val SmokedGlassQuietMid = Color(0x730B0E0F)
val SmokedGlassQuietBottom = Color(0x7D101416)

// D2 Smoked Rose Quartz Glass (Profile spotlight badge card)
val SmokedRoseQuartzTop = Color(0xB54A2736)
val SmokedRoseQuartzMid = Color(0x9624131B)
val SmokedRoseQuartzBottom = Color(0xA6381D29)

// Translucent G1 Frost Key on Dark Tray (TabSwitcher active sliding key)
val MachinedFrostKeyTop = Color(0xADFAF6F8)
val MachinedFrostKeyBottom = Color(0x8AE4DCE1)
