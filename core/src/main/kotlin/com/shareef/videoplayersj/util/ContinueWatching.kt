package com.shareef.videoplayersj.util

/**
 * Picks what goes in "Continue watching": one entry per show, plus part-watched movies.
 *
 * For a show, the most recently watched episode decides: if it's part-watched it's offered
 * again; if it was finished, the next unwatched episode is offered instead, and a show with
 * nothing left to watch drops off the list.
 */
object ContinueWatching {

    /** How far through a video counts as having watched it: the rest is usually credits. */
    const val WATCHED_FRACTION = 0.95

    /** Whether a video stopped at [positionMs] counts as watched. */
    fun isWatched(positionMs: Long, durationMs: Long, reachedEnd: Boolean): Boolean =
        reachedEnd || (durationMs > 0 && positionMs >= durationMs * WATCHED_FRACTION)

    data class Progress(
        val videoId: Long,
        /** Null for a video that isn't part of a show. */
        val showId: Long?,
        val positionMs: Long,
        val isFinished: Boolean,
        val lastWatchedAt: Long,
    )

    /**
     * Returns the video ids to show, most recently watched first.
     *
     * [episodesOf] gives a show's episodes in viewing order; [isFinished] says whether a video
     * has been watched to the end.
     */
    fun pick(
        progress: List<Progress>,
        episodesOf: (showId: Long) -> List<Long>,
        isFinished: (videoId: Long) -> Boolean,
        limit: Int,
    ): List<Long> {
        val decidedShows = HashSet<Long>()
        val picked = LinkedHashSet<Long>()
        for (entry in progress.sortedByDescending { it.lastWatchedAt }) {
            if (picked.size >= limit) break
            val inProgress = !entry.isFinished && entry.positionMs > 0
            val showId = entry.showId
            if (showId == null) {
                if (inProgress) picked += entry.videoId
                continue
            }
            // Something marked unwatched says nothing about where the viewer is in the show.
            if (!inProgress && !entry.isFinished) continue
            if (!decidedShows.add(showId)) continue
            val next = if (inProgress) {
                entry.videoId
            } else {
                val episodes = episodesOf(showId)
                episodes.drop(episodes.indexOf(entry.videoId) + 1).firstOrNull { !isFinished(it) }
            }
            next?.let { picked += it }
        }
        return picked.toList()
    }
}
