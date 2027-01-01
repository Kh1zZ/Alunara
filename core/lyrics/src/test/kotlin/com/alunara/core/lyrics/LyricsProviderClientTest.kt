package com.alunara.core.lyrics

import com.alunara.core.domain.model.ArtistRef
import com.alunara.core.domain.model.Track
import moe.rukamori.archivetune.simpmusic.models.LyricsData
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsProviderClientTest {
    private val sampleTrack =
        Track(
            id = "video123",
            title = "Sample Song",
            artists = listOf(ArtistRef(null, "Sample Artist")),
            durationSeconds = 210,
        )

    private fun candidate(
        duration: Int? = null,
        title: String? = null,
        artist: String? = null,
        syncedLyrics: String? = "[00:05.00]Line",
    ) = LyricsData(
        id = null,
        videoId = null,
        title = title,
        artist = artist,
        album = null,
        duration = duration,
        syncedLyrics = syncedLyrics,
        plainLyrics = null,
        richSyncLyrics = null,
        vote = null,
    )

    @Test
    fun selectBestSimpMusicTrack_prefersMatchingTitleOverCloserDurationCandidate() {
        val selected =
            selectBestSimpMusicTrack(
                tracks =
                    listOf(
                        candidate(duration = 210, title = "Totally Different Song", artist = "Different Band"),
                        candidate(duration = 213, title = "Sample Song", artist = "Sample Artist"),
                    ),
                track = sampleTrack,
            )

        assertEquals("Sample Song", selected?.title)
    }

    @Test
    fun selectBestSimpMusicTrack_usesIdentityInsteadOfBlindFirstCandidateWhenDurationUnknown() {
        val selected =
            selectBestSimpMusicTrack(
                tracks =
                    listOf(
                        candidate(title = "Totally Different Song", artist = "Different Band"),
                        candidate(title = "Sample Song", artist = "Sample Artist"),
                    ),
                track = sampleTrack.copy(durationSeconds = null),
            )

        assertEquals("Sample Song", selected?.title)
    }

    @Test
    fun selectBestSimpMusicTrack_returnsSingleCandidateRegardlessOfIdentity() {
        val selected =
            selectBestSimpMusicTrack(
                tracks = listOf(candidate(duration = 999, title = "Whatever Song")),
                track = sampleTrack,
            )

        assertEquals("Whatever Song", selected?.title)
    }

    @Test
    fun selectBestSimpMusicTrack_skipsCandidatesWithoutAnyLyrics() {
        val selected =
            selectBestSimpMusicTrack(
                tracks =
                    listOf(
                        candidate(title = "Sample Song", artist = "Sample Artist", syncedLyrics = " "),
                        candidate(title = "Other Song", artist = "Other Artist", syncedLyrics = "[00:05.00]Line"),
                    ),
                track = sampleTrack,
            )

        assertEquals("Other Song", selected?.title)
    }
}
