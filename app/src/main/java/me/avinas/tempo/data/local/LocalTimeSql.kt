package me.avinas.tempo.data.local

/**
 * SQL fragments that bucket a `listening_events` row by the local wall clock of the place the
 * play happened, instead of by whatever timezone the phone is in at query time.
 *
 * Every streak, timing badge and day/hour aggregate used SQLite's `'localtime'` modifier, which
 * re-renders *all* history through the device's current offset. A trip therefore rewrote the
 * past: a UK evening play landed in 00:00-05:00 Thailand time, listening days collapsed, a
 * 110-day streak read as 40, and night-owl badges appeared on arrival and vanished on the way
 * home. `listening_events.tz_offset_minutes` (schema 58) stores the offset that was in effect
 * when the play was recorded, so a row renders the same wherever the phone is.
 *
 * A row written without an offset -- anything predating the column, or a path that does not set
 * one -- falls back to the device's current offset, which is exactly what `'localtime'` resolved
 * to before. The `COALESCE` is deliberate: without it a NULL offset would poison the arithmetic
 * and silently drop the row out of its day bucket rather than merely approximating it.
 *
 * Replacing only the time argument keeps every `WHERE timestamp >= :startTime` filter intact, so
 * query plans and indices are unchanged; the arithmetic is a constant-time operation on a column
 * that is already being read.
 */
object LocalTimeSql {
    const val MIN_VALID_OFFSET_MINUTES = -1080
    const val MAX_VALID_OFFSET_MINUTES = 1080
    const val MAX_MIDNIGHT_SPAN_MS = 12L * 60L * 60L * 1000L

    /** Historical device offset in seconds at the row's own timestamp (preserves DST). */
    private const val ROW_DEVICE_OFFSET_SECONDS =
        "(strftime('%s', datetime(timestamp / 1000, 'unixepoch', 'localtime')) - timestamp / 1000)"

    private const val ROW_DEVICE_OFFSET_SECONDS_LE =
        "(strftime('%s', datetime(le.timestamp / 1000, 'unixepoch', 'localtime')) - le.timestamp / 1000)"

    private const val END_ROW_DEVICE_OFFSET_SECONDS =
        "(strftime('%s', datetime(end_timestamp / 1000, 'unixepoch', 'localtime')) - end_timestamp / 1000)"

    /** Offset of a `listening_events` row as UTC seconds: guarded stored value, or row's historical device offset. */
    const val OFFSET_SECONDS =
        "(CASE WHEN tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES " +
            "THEN tz_offset_minutes * 60 ELSE $ROW_DEVICE_OFFSET_SECONDS END)"

    const val OFFSET_SECONDS_LE =
        "(CASE WHEN le.tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES " +
            "THEN le.tz_offset_minutes * 60 ELSE $ROW_DEVICE_OFFSET_SECONDS_LE END)"

    private const val END_OFFSET_SECONDS =
        "(CASE WHEN tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES " +
            "THEN tz_offset_minutes * 60 ELSE $END_ROW_DEVICE_OFFSET_SECONDS END)"

    /** `listening_events.timestamp` shifted into the offset the play was recorded in. */
    const val LOCAL_EPOCH = "timestamp / 1000 + $OFFSET_SECONDS"
    const val LOCAL_EPOCH_LE = "le.timestamp / 1000 + $OFFSET_SECONDS_LE"
    const val LOCAL_END_EPOCH = "end_timestamp / 1000 + $END_OFFSET_SECONDS"

    /** Local wall-clock rendering of an event, for the two table aliases in use. */
    const val LOCAL_DATETIME = "datetime($LOCAL_EPOCH, 'unixepoch')"
    const val LOCAL_DATETIME_LE = "datetime($LOCAL_EPOCH_LE, 'unixepoch')"

    /** Hour of day (0-23) in the zone the play was recorded in. */
    const val LOCAL_HOUR = "CAST(strftime('%H', $LOCAL_EPOCH, 'unixepoch') AS INTEGER)"

    /** Calendar day (YYYY-MM-DD) in the zone the play was recorded in. */
    const val LOCAL_DAY = "date($LOCAL_EPOCH, 'unixepoch')"
    const val LOCAL_END_DAY = "date($LOCAL_END_EPOCH, 'unixepoch')"

    /**
     * Month of first listen in the discovery-trend subquery.
     *
     * `MIN(first_listen)` picks the row whose stored offset describes that first play; SQLite's
     * bare-column rule takes it from the same row the aggregate came from.
     */
    const val LOCAL_DISCOVERY_MONTH =
        "strftime('%Y-%m', datetime(min_timestamps.first_listen / 1000 + " +
            "(CASE WHEN min_timestamps.tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES " +
            "THEN min_timestamps.tz_offset_minutes * 60 " +
            "ELSE (strftime('%s', datetime(min_timestamps.first_listen / 1000, 'unixepoch', 'localtime')) - min_timestamps.first_listen / 1000) END), 'unixepoch'))"

    const val STREAK_DAYS_QUERY =
        """
        SELECT
            listen_date,
            MIN(ts) AS min_ts,
            MAX(ts) AS max_ts,
            CAST(NULLIF(SUBSTR(MIN(printf('%019d:%s', ts, COALESCE(CAST(valid_offset AS TEXT), ''))), 21), '') AS INTEGER) AS first_offset,
            CAST(NULLIF(SUBSTR(MAX(printf('%019d:%s', ts, COALESCE(CAST(valid_offset AS TEXT), ''))), 21), '') AS INTEGER) AS last_offset
        FROM (
            SELECT
                $LOCAL_DAY AS listen_date,
                timestamp AS ts,
                CASE WHEN tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES THEN tz_offset_minutes ELSE NULL END AS valid_offset
            FROM listening_events
            WHERE timestamp > 0
            UNION ALL
            SELECT
                $LOCAL_END_DAY AS listen_date,
                end_timestamp AS ts,
                CASE WHEN tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES THEN tz_offset_minutes ELSE NULL END AS valid_offset
            FROM listening_events
            WHERE timestamp > 0
              AND was_interrupted = 0
              AND playDuration > 0
              AND end_timestamp IS NOT NULL
              AND end_timestamp > timestamp
              AND (end_timestamp - timestamp) <= $MAX_MIDNIGHT_SPAN_MS
              AND $LOCAL_END_DAY != $LOCAL_DAY
        )
        WHERE listen_date IS NOT NULL
        GROUP BY listen_date
        ORDER BY listen_date DESC
        """

    const val LATEST_VALID_OFFSET_QUERY =
        """
        SELECT CASE WHEN tz_offset_minutes BETWEEN $MIN_VALID_OFFSET_MINUTES AND $MAX_VALID_OFFSET_MINUTES THEN tz_offset_minutes ELSE NULL END
        FROM listening_events
        WHERE timestamp > 0 AND timestamp <= :maxTimestampMs
        ORDER BY timestamp DESC LIMIT 1
        """
}
