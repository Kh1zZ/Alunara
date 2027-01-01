package moe.rukamori.archivetune.lrclib.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackTest {
    private fun track(
        id: Int,
        trackName: String,
        artistName: String,
        duration: Double,
        synced: Boolean = true,
    ) = Track(
        id = id,
        trackName = trackName,
        artistName = artistName,
        duration = duration,
        plainLyrics = "plain $id",
        syncedLyrics = if (synced) "[00:01.00]Line $id" else null,
    )

    @Test
    fun bestMatchingFor_prefersMatchingTitleOverCloserDurationCandidate() {
        val candidates =
            listOf(
                track(1, "Totally Different Song", "Different Band", duration = 210.0),
                track(2, "Sample Song", "Sample Artist", duration = 213.0),
            )

        val selected =
            candidates.bestMatchingFor(
                duration = 210,
                trackName = "Sample Song",
                artistName = "Sample Artist",
            )

        assertEquals(2, selected?.id)
    }

    @Test
    fun bestMatchingFor_returnsNullWhenNoCandidateWithinDurationWindow() {
        val candidates = listOf(track(1, "Sample Song", "Sample Artist", duration = 220.0))

        val selected =
            candidates.bestMatchingFor(
                duration = 210,
                trackName = "Sample Song",
                artistName = "Sample Artist",
            )

        assertNull(selected)
    }

    @Test
    fun bestMatchingFor_fallsBackToClosestDurationWhenNoTitleMatches() {
        val candidates =
            listOf(
                track(1, "Unrelated Song A", "Unknown Band", duration = 210.0),
                track(2, "Unrelated Song B", "Unknown Band", duration = 211.0),
            )

        val selected =
            candidates.bestMatchingFor(
                duration = 210,
                trackName = "Sample Song",
                artistName = "Sample Artist",
            )

        assertEquals(1, selected?.id)
    }

    @Test
    fun bestMatchingFor_prefersSyncedLyricsOnIdentityAndDurationTie() {
        val candidates =
            listOf(
                track(1, "Sample Song", "Sample Artist", duration = 210.0, synced = false),
                track(2, "Sample Song", "Sample Artist", duration = 210.0, synced = true),
            )

        val selected =
            candidates.bestMatchingFor(
                duration = 210,
                trackName = "Sample Song",
                artistName = "Sample Artist",
            )

        assertEquals(2, selected?.id)
    }
}
