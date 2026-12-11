package me.avinas.tempo.data.analytics

/**
 * The user-facing data dictionary: exactly what Tempo reports, rendered by
 * `YourDataScreen` and mirrored in `docs/ANALYTICS.md`.
 *
 * It lives in code next to [AnalyticsEvent] on purpose. `AnalyticsCatalogTest` asserts this
 * list matches the events that actually exist — same names, same property keys — so the
 * published list cannot drift from reality.
 *
 * These strings are not translated: they are technical identifiers that must match the event
 * names exactly, so a translated copy would be worse than an English one.
 */
data class AnalyticsCatalogEntry(
    val event: String,
    val what: String,
    val properties: List<String>,
)

object AnalyticsCatalog {
    val entries: List<AnalyticsCatalogEntry> =
        listOf(
            AnalyticsCatalogEntry(
                event = "startup_slow",
                what = "Sent only when app startup takes longer than 1 second, as a time range. Normal launches send nothing.",
                properties = listOf("startup"),
            ),
            AnalyticsCatalogEntry(
                event = "feature_first_used",
                what = "Sent once the first time you use a feature, so unused tools can be improved or simplified. Never sent again for that feature.",
                properties = listOf("feature"),
            ),
            AnalyticsCatalogEntry(
                event = "onboarding_step",
                what = "Which setup step was shown, whether you continued, skipped, or went back, and a time range — to spot confusing steps.",
                properties = listOf("step", "action", "dur"),
            ),
            AnalyticsCatalogEntry(
                event = "onboarding_completed",
                what = "Sent when setup finishes, with the skipped-step count and total time as broad ranges.",
                properties = listOf("skipped", "total_dur"),
            ),
            AnalyticsCatalogEntry(
                event = "install_once",
                what = "Sent once per install with the app version and a broad Android version group (such as 33-35) to see which releases are in use.",
                properties = listOf("app_version", "android_api"),
            ),
            AnalyticsCatalogEntry(
                event = "tracking_health",
                what = "Sent at most once a day if background music detection stopped and had to be restarted, with a rough downtime range and recovery method.",
                properties = listOf("severity", "by", "recovery"),
            ),
            AnalyticsCatalogEntry(
                event = "daily_activity",
                what = "Sent at most once a day when Tempo is active, plus whether music detection was offline — used only to count active installs without knowing what you played.",
                properties = listOf("listener_down"),
            ),
            AnalyticsCatalogEntry(
                event = "listening_activity",
                what = "Yesterday's listen count and number of music apps as broad ranges (like 6-25), plus whether you opened Tempo. Never includes song, artist, or app names.",
                properties = listOf("listens", "apps", "ui_opened"),
            ),
            AnalyticsCatalogEntry(
                event = "import_run",
                what = "Whether a history import (like Last.fm or Spotify export) succeeded or failed, with the source, item count range, duration range, and general error category.",
                properties = listOf("provider", "phase", "records", "dur", "error_class"),
            ),
            AnalyticsCatalogEntry(
                event = "enrichment_failure",
                what = "Sent at most once a day only if artwork or metadata lookup fails, with what started it, backlog size range, duration range, and error category.",
                properties = listOf("trigger", "backlog", "error_class", "dur"),
            ),
            AnalyticsCatalogEntry(
                event = "backup_run",
                what = "Whether a local or Google Drive backup succeeded, with rough size and duration ranges.",
                properties = listOf("target", "ok", "size", "dur"),
            ),
            AnalyticsCatalogEntry(
                event = "crash",
                what = "Sent if the app crashes: only the obfuscated class and line number, app version, and device model — never the error message or any song or notification text.",
                properties = listOf("crash_class", "top_frame", "app_version"),
            ),
        )
}
