package com.shareef.videoplayersj.util

import com.shareef.videoplayersj.util.ContinueWatching.Progress
import kotlin.test.Test
import kotlin.test.assertEquals

class ContinueWatchingTest {

    // Show 1 has episodes 11..14, show 2 has 21..22; 30 and 31 are movies.
    private val episodes = mapOf(1L to listOf(11L, 12L, 13L, 14L), 2L to listOf(21L, 22L))

    private fun pick(vararg progress: Progress) = ContinueWatching.pick(
        progress.toList(),
        episodesOf = { episodes[it].orEmpty() },
        isFinished = { id -> progress.any { it.videoId == id && it.isFinished } },
        limit = 12,
    )

    private fun watching(id: Long, show: Long?, at: Long) = Progress(id, show, positionMs = 60_000, isFinished = false, lastWatchedAt = at)
    private fun finished(id: Long, show: Long?, at: Long) = Progress(id, show, positionMs = 1_000_000, isFinished = true, lastWatchedAt = at)

    @Test
    fun oneEntryPerShowFromTheLatestEpisode() {
        assertEquals(listOf(13L), pick(watching(11, 1, at = 1), watching(12, 1, at = 2), watching(13, 1, at = 3)))
    }

    @Test
    fun finishedEpisodeOffersTheNextOne() {
        assertEquals(listOf(13L), pick(finished(11, 1, at = 1), finished(12, 1, at = 2)))
    }

    @Test
    fun nextEpisodeSkipsOnesAlreadyWatched() {
        assertEquals(listOf(14L), pick(finished(13, 1, at = 1), finished(12, 1, at = 2)))
    }

    @Test
    fun finishedShowDropsOff() {
        assertEquals(emptyList(), pick(finished(21, 2, at = 1), finished(22, 2, at = 2)))
    }

    @Test
    fun showsAndMoviesOrderedByLastWatched() {
        assertEquals(
            listOf(30L, 22L, 12L),
            pick(watching(11, 1, at = 1), watching(12, 1, at = 2), finished(21, 2, at = 3), watching(30, null, at = 4), finished(31, null, at = 5)),
        )
    }

    @Test
    fun markedUnwatchedIsIgnored() {
        val unwatched = Progress(13, 1, positionMs = 0, isFinished = false, lastWatchedAt = 9)
        assertEquals(listOf(12L), pick(watching(12, 1, at = 1), unwatched))
    }
}
