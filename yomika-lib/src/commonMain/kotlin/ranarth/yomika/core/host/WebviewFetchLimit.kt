package ranarth.yomika.core.host

// Per-source ceiling for the hidden WebView lane: one page at a time and at
// most twelve launches per minute. Pure decision so the caller owns the state
// and the clock; AndroidWebviewFetcher keeps the per-source in-flight count
// and launch timestamps. The capture lane QUEUES for a slot (bounded wait)
// instead of returning nil: a normal manga flow (catalog -> chapter list ->
// pages -> next chapter, each a capture, plus retries) legitimately exceeds
// a handful of launches per minute, and an instant nil surfaced to the user
// as "episodes 0" / "Chapter pages are empty" with no way to tell it apart
// from a broken source. The ceiling still bounds a runaway plugin.
object WebviewFetchLimit {
    const val MAX_CONCURRENT = 1
    const val MAX_PER_WINDOW = 12
    const val WINDOW_MS = 60_000L

    fun allows(inFlight: Int, recentStarts: List<Long>, nowMs: Long): Boolean =
        inFlight < MAX_CONCURRENT &&
            recentStarts.count { nowMs - it < WINDOW_MS } < MAX_PER_WINDOW
}
