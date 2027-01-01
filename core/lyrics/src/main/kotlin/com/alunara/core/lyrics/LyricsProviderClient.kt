package com.alunara.core.lyrics

import com.alunara.core.domain.model.LyricsProviderId
import com.alunara.core.domain.model.Track
import moe.rukamori.archivetune.kugou.KuGou
import moe.rukamori.archivetune.lrclib.LrcLib
import moe.rukamori.archivetune.simpmusic.models.LyricsData
import moe.rukamori.archivetune.simpmusic.SimpMusicLyrics

interface LyricsProviderClient {
    val id: LyricsProviderId

    suspend fun fetchRawLyrics(track: Track): Result<String>
}

object LrcLibProviderClient : LyricsProviderClient {
    override val id: LyricsProviderId = LyricsProviderId.LRCLIB

    override suspend fun fetchRawLyrics(track: Track): Result<String> =
        LrcLib.getLyrics(
            title = track.title,
            artist = track.primaryArtistName,
            duration = track.durationSeconds ?: -1,
            album = track.album?.title,
        )
}

object SimpMusicProviderClient : LyricsProviderClient {
    override val id: LyricsProviderId = LyricsProviderId.SIMPMUSIC

    override suspend fun fetchRawLyrics(track: Track): Result<String> =
        runCatching {
            val tracks = SimpMusicLyrics.getLyricsByVideoId(track.id)
            if (tracks.isEmpty()) {
                throw IllegalStateException("Lyrics unavailable")
            }
            val bestMatch = selectBestSimpMusicTrack(tracks, track)
            bestMatch?.richSyncLyrics?.takeIf { it.isNotBlank() }
                ?: bestMatch?.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: bestMatch?.plainLyrics?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Lyrics unavailable")
        }
}

object KuGouProviderClient : LyricsProviderClient {
    override val id: LyricsProviderId = LyricsProviderId.KUGOU

    override suspend fun fetchRawLyrics(track: Track): Result<String> =
        KuGou.getLyrics(
            title = track.title,
            artist = track.primaryArtistName,
            duration = track.durationSeconds ?: -1,
        )
}

/**
 * Picks the SimpMusic candidate by combined identity (title/artist) and duration score instead of
 * trusting the first entry: the API can return several songs for one video id, and a duration-only
 * match can hand back lyrics for a different recording. Identity-passing candidates outrank closer
 * duration matches; candidates without identity hints degrade to duration ordering.
 */
internal fun selectBestSimpMusicTrack(
    tracks: List<LyricsData>,
    track: Track,
): LyricsData? {
    if (tracks.isEmpty()) return null
    return tracks
        .sortedWith(
            compareBy<LyricsData> { candidate ->
                val identity = lyricsCandidateIdentitySimilarity(candidate.title, candidate.artist, track.title, track.primaryArtistName)
                if (identity >= LYRICS_MIN_IDENTITY_SIMILARITY) 0 else 1
            }
                .thenBy { candidate -> lyricsDurationPenalty(candidate.duration, track.durationSeconds, SIMPMUSIC_DURATION_WINDOW_SECONDS) }
                .thenByDescending { candidate -> lyricsCandidateIdentitySimilarity(candidate.title, candidate.artist, track.title, track.primaryArtistName) },
        )
        .firstOrNull { it.hasAnyLyrics() }
}

private fun LyricsData.hasAnyLyrics(): Boolean =
    !richSyncLyrics.isNullOrBlank() || !syncedLyrics.isNullOrBlank() || !plainLyrics.isNullOrBlank()

private const val SIMPMUSIC_DURATION_WINDOW_SECONDS = 5
