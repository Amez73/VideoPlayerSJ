package com.shareef.videoplayersj.data.repository

import android.content.Context
import android.net.Uri
import com.shareef.videoplayersj.data.local.db.dao.LibraryFolderDao
import com.shareef.videoplayersj.data.local.db.dao.ShowDao
import com.shareef.videoplayersj.data.local.db.dao.VideoDao
import com.shareef.videoplayersj.data.local.db.dao.VideoWithProgress
import com.shareef.videoplayersj.data.local.db.entity.ShowEntity
import com.shareef.videoplayersj.data.local.db.entity.VideoEntity
import com.shareef.videoplayersj.data.parser.EpisodeTitleParser
import com.shareef.videoplayersj.data.parser.ParsedFileName
import com.shareef.videoplayersj.data.parser.TitleClusterer
import com.shareef.videoplayersj.data.saf.SafFolderScanner
import com.shareef.videoplayersj.data.saf.ScannedFile
import com.shareef.videoplayersj.model.ContinueWatchingItem
import com.shareef.videoplayersj.model.LibraryShow
import com.shareef.videoplayersj.model.LibraryVideo
import com.shareef.videoplayersj.util.ContinueWatching
import com.shareef.videoplayersj.util.normalizeToTokens
import com.shareef.videoplayersj.util.overlapCoefficient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.IdentityHashMap

private const val SHOW_MATCH_THRESHOLD = 0.75
private const val CONTINUE_WATCHING_LIMIT = 12

private data class ScannedEpisode(
    val file: ScannedFile,
    val folderUri: String,
    val parsed: ParsedFileName,
)

class LibraryRepository(
    private val context: Context,
    private val libraryFolderDao: LibraryFolderDao,
    private val showDao: ShowDao,
    private val videoDao: VideoDao,
) {

    fun observeShows(): Flow<List<LibraryShow>> =
        showDao.getAllWithEpisodeCount().map { list ->
            list.map {
                LibraryShow(
                    id = it.show.id,
                    canonicalTitle = it.show.canonicalTitle,
                    episodeCount = it.episodeCount,
                    thumbnailVideoId = it.thumbnailVideoId,
                    thumbnailUri = it.thumbnailUri,
                )
            }
        }

    fun observeShowTitle(showId: Long): Flow<String?> =
        showDao.getById(showId).map { it?.canonicalTitle }

    fun observeUngroupedVideos(): Flow<List<LibraryVideo>> =
        videoDao.getUngrouped().map { list -> list.map { it.toLibraryVideo() } }

    fun observeEpisodes(showId: Long): Flow<List<LibraryVideo>> =
        videoDao.getByShowId(showId).map { list -> list.map { it.toLibraryVideo() } }

    fun observeVideo(videoId: Long): Flow<LibraryVideo?> =
        videoDao.getById(videoId).map { it?.toLibraryVideo() }

    /** The episode after [videoId] in its show; null for a show's last episode or a movie. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeNextEpisode(videoId: Long): Flow<LibraryVideo?> =
        videoDao.getById(videoId).flatMapLatest { current ->
            val showId = current?.video?.showId ?: return@flatMapLatest flowOf(null)
            videoDao.getByShowId(showId).map { episodes ->
                val index = episodes.indexOfFirst { it.video.id == videoId }
                if (index < 0) null else episodes.getOrNull(index + 1)?.toLibraryVideo()
            }
        }

    /** One entry per show (its current or next episode) plus part-watched movies. */
    fun observeContinueWatching(limit: Int = CONTINUE_WATCHING_LIMIT): Flow<List<ContinueWatchingItem>> =
        videoDao.getAllWithShow().map { rows ->
            val byId = rows.associateBy { it.video.id }
            val episodesByShow = rows.filter { it.video.showId != null }
                .groupBy { it.video.showId!! }
                .mapValues { (_, episodes) ->
                    episodes.map { it.video }
                        .sortedWith(compareBy<VideoEntity, Int?>(nullsFirst()) { it.season }.thenBy(nullsFirst()) { it.episode })
                        .map { it.id }
                }
            val history = rows.mapNotNull { row ->
                val progress = row.progress ?: return@mapNotNull null
                ContinueWatching.Progress(row.video.id, row.video.showId, progress.positionMs, progress.isFinished, progress.lastWatchedAt)
            }
            ContinueWatching.pick(
                progress = history,
                episodesOf = { showId -> episodesByShow[showId].orEmpty() },
                isFinished = { id -> byId[id]?.progress?.isFinished == true },
                limit = limit,
            ).mapNotNull { id ->
                val row = byId[id] ?: return@mapNotNull null
                ContinueWatchingItem(
                    video = VideoWithProgress(row.video, row.progress).toLibraryVideo(),
                    showTitle = row.showTitle,
                )
            }
        }

    /** Re-walks every picked folder, re-parses filenames, re-clusters into shows, and syncs Room.
     * Only ever runs on an explicit "add folder" or manual refresh — never on cold start. */
    suspend fun rescanAll() = withContext(Dispatchers.IO) {
        val folders = libraryFolderDao.getAll().first()

        val allEpisodes = mutableListOf<ScannedEpisode>()
        for (folder in folders) {
            val files = SafFolderScanner.scan(context, Uri.parse(folder.treeUriString))
            for (file in files) {
                allEpisodes += ScannedEpisode(
                    file = file,
                    folderUri = folder.treeUriString,
                    parsed = EpisodeTitleParser.parse(file.displayName),
                )
            }
            libraryFolderDao.updateLastScanned(folder.treeUriString, System.currentTimeMillis())
        }

        // Identity (not structural equality) keyed, since two distinct scanned files could
        // legitimately parse to an identical ParsedFileName.
        val parsedToEpisode = IdentityHashMap<ParsedFileName, ScannedEpisode>()
        allEpisodes.forEach { parsedToEpisode[it.parsed] = it }

        val clusters = TitleClusterer.cluster(allEpisodes.map { it.parsed })
        val existingShows = showDao.getAllSnapshot()

        val videosToUpsert = mutableListOf<VideoEntity>()

        for (cluster in clusters) {
            val clusterTokens = normalizeToTokens(cluster.canonicalTitle)
            val bestShow = existingShows
                .map { show -> show to overlapCoefficient(clusterTokens, show.matchTokens.split(",").filter(String::isNotBlank)) }
                .filter { it.second >= SHOW_MATCH_THRESHOLD }
                .maxByOrNull { it.second }
                ?.first

            val showId = bestShow?.id ?: showDao.insert(
                ShowEntity(canonicalTitle = cluster.canonicalTitle, matchTokens = clusterTokens.joinToString(",")),
            )

            for (parsed in cluster.episodes) {
                val scanned = parsedToEpisode[parsed] ?: continue
                videosToUpsert += buildVideoEntity(scanned, showId)
            }
        }

        for (episode in allEpisodes) {
            if (!episode.parsed.isEpisode) {
                videosToUpsert += buildVideoEntity(episode, showId = null)
            }
        }

        videoDao.upsertAll(videosToUpsert)

        val currentUrisByFolder = allEpisodes.groupBy({ it.folderUri }, { it.file.documentUri.toString() })
        for (folder in folders) {
            videoDao.deleteMissing(folder.treeUriString, currentUrisByFolder[folder.treeUriString] ?: emptyList())
        }
        showDao.deleteOrphaned()
    }

    private suspend fun buildVideoEntity(scanned: ScannedEpisode, showId: Long?): VideoEntity {
        val uriString = scanned.file.documentUri.toString()
        // Look up the existing row (if any) so the entity keeps its id/durationMs — required for
        // @Upsert to UPDATE in place rather than create a new row that orphans watch progress.
        val existing = videoDao.getByUri(uriString)
        return VideoEntity(
            id = existing?.id ?: 0,
            documentUriString = uriString,
            folderTreeUri = scanned.folderUri,
            showId = showId,
            rawFileName = scanned.parsed.rawFileName,
            season = scanned.parsed.season,
            episode = scanned.parsed.episode,
            episodeTitle = scanned.parsed.episodeTitle,
            displayTitle = buildDisplayTitle(scanned.parsed),
            durationMs = existing?.durationMs,
            sizeBytes = scanned.file.sizeBytes,
            lastModified = scanned.file.lastModified,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
        )
    }

    private fun buildDisplayTitle(parsed: ParsedFileName): String {
        if (!parsed.isEpisode) return parsed.title.ifBlank { parsed.rawFileName }
        val seasonEpisode = if (parsed.season != null && parsed.episode != null) {
            "S%02dE%02d".format(parsed.season, parsed.episode)
        } else {
            parsed.episode?.let { "Episode $it" }.orEmpty()
        }
        return listOfNotNull(seasonEpisode.ifBlank { null }, parsed.episodeTitle)
            .joinToString(" - ")
            .ifBlank { parsed.title.ifBlank { parsed.rawFileName } }
    }

    private fun VideoWithProgress.toLibraryVideo() = LibraryVideo(
        id = video.id,
        documentUriString = video.documentUriString,
        displayTitle = video.displayTitle,
        season = video.season,
        episode = video.episode,
        episodeTitle = video.episodeTitle,
        durationMs = video.durationMs,
        positionMs = progress?.positionMs ?: 0L,
        isFinished = progress?.isFinished ?: false,
    )
}
