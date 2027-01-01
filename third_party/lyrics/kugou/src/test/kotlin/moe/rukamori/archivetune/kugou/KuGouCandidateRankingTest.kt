package moe.rukamori.archivetune.kugou

import moe.rukamori.archivetune.kugou.models.Keyword
import moe.rukamori.archivetune.kugou.models.SearchSongResponse
import org.junit.Assert.assertEquals
import org.junit.Test

class KuGouCandidateRankingTest {
    private fun song(
        duration: Int,
        hash: String,
        songName: String? = null,
        singerName: String? = null,
    ) = SearchSongResponse.Data.Info(
        duration = duration,
        hash = hash,
        songName = songName,
        singerName = singerName,
    )

    @Test
    fun rankLyricSongs_prefersMatchingTitleOverCloserDurationCandidate() {
        val ranked =
            KuGou.rankLyricSongs(
                songs =
                    listOf(
                        song(duration = 210, hash = "wrong", songName = "Totally Different Song", singerName = "Different Band"),
                        song(duration = 213, hash = "right", songName = "Sample Song", singerName = "Sample Artist"),
                    ),
                keyword = Keyword(title = "Sample Song", artist = "Sample Artist"),
                duration = 210,
            )

        assertEquals("right", ranked.first().hash)
    }

    @Test
    fun rankLyricSongs_excludesSongsOutsideDurationTolerance() {
        val ranked =
            KuGou.rankLyricSongs(
                songs =
                    listOf(
                        song(duration = 210, hash = "in-window"),
                        song(duration = 216, hash = "out-of-window"),
                    ),
                keyword = Keyword(title = "Sample Song", artist = "Sample Artist"),
                duration = 210,
            )

        assertEquals(listOf("in-window"), ranked.map { it.hash })
    }

    @Test
    fun rankLyricSongs_ordersUnnamedSongsByDurationProximity() {
        val ranked =
            KuGou.rankLyricSongs(
                songs =
                    listOf(
                        song(duration = 214, hash = "far"),
                        song(duration = 211, hash = "near"),
                    ),
                keyword = Keyword(title = "Sample Song", artist = "Sample Artist"),
                duration = 210,
            )

        assertEquals(listOf("near", "far"), ranked.map { it.hash })
    }

    @Test
    fun rankLyricSongs_prefersTitleMatchEvenWhenDurationIsUnknown() {
        val ranked =
            KuGou.rankLyricSongs(
                songs =
                    listOf(
                        song(duration = 180, hash = "first-hit", songName = "Totally Different Song", singerName = "Different Band"),
                        song(duration = 300, hash = "identity", songName = "Sample Song", singerName = "Sample Artist"),
                    ),
                keyword = Keyword(title = "Sample Song", artist = "Sample Artist"),
                duration = -1,
            )

        assertEquals("identity", ranked.first().hash)
    }
}
