package com.alunara.core.lyrics

import com.alunara.core.domain.model.ArtistRef
import com.alunara.core.domain.model.LyricsDocument
import com.alunara.core.domain.model.LyricsProviderId
import com.alunara.core.domain.model.SyncedLyricLine
import com.alunara.core.domain.model.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ArchiveTuneLyricsAdapterTest {
    private val sampleTrack =
        Track(
            id = "video123",
            title = "Sample Song",
            artists = listOf(ArtistRef(null, "Sample Artist")),
            durationSeconds = 210,
        )

    private class FakeProvider(
        override val id: LyricsProviderId,
        private val delayMs: Long = 0L,
        private val activeCounter: AtomicInteger,
        private val maxObserved: AtomicInteger,
        private val resultProvider: () -> Result<String>,
    ) : LyricsProviderClient {
        override suspend fun fetchRawLyrics(track: Track): Result<String> {
            val current = activeCounter.incrementAndGet()
            maxObserved.updateAndGet { prev -> maxOf(prev, current) }
            try {
                if (delayMs > 0) delay(delayMs)
                return resultProvider()
            } finally {
                activeCounter.decrementAndGet()
            }
        }
    }

    @Test
    fun fetchLyrics_prefersWordSyncOverLineSyncAndPlainAndRespectsConcurrencyLimit() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.LRCLIB, 20L, active, maxObserved) {
                                Result.success("[00:05.00]Line synced only")
                            },
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 20L, active, maxObserved) {
                                Result.success("[00:05.00] <00:05.00>Word <00:05.50>synced")
                            },
                            FakeProvider(LyricsProviderId.KUGOU, 20L, active, maxObserved) {
                                error("Should not need third provider once word-synced lyrics are found")
                            },
                        ),
                    maxConcurrentRequests = 2,
                )

            val doc = adapter.fetchLyrics(sampleTrack)
            assertTrue(doc is LyricsDocument.Synced)
            val synced = doc as LyricsDocument.Synced
            assertEquals(LyricsProviderId.SIMPMUSIC, synced.provider)
            assertTrue(synced.isWordSynced)
            assertTrue("Expected max <= 2 concurrent requests, got ${maxObserved.get()}", maxObserved.get() <= 2)
        }

    @Test
    fun fetchLyrics_checksFallbackBatchWhenPrimaryOnlyHasLineSync() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.LRCLIB, 10L, active, maxObserved) {
                                Result.success("[00:05.00]Line sync")
                            },
                            FakeProvider(LyricsProviderId.KUGOU, 10L, active, maxObserved) {
                                Result.success("Plain only")
                            },
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 10L, active, maxObserved) {
                                Result.success("[00:05.00] <00:05.00>Word <00:05.50>upgrade")
                            },
                        ),
                    maxConcurrentRequests = 2,
                )

            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.SIMPMUSIC, doc.provider)
            assertTrue(doc.isWordSynced)
        }

    @Test
    fun fetchLyrics_withPreferredProviderQueriesOnlyRequestedProvider() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 0L, active, maxObserved) {
                                error("Should not call SIMPMUSIC when LRCLIB requested")
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 0L, active, maxObserved) {
                                Result.success("[00:10.00]Requested provider line")
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack, preferredProvider = LyricsProviderId.LRCLIB) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.LRCLIB, doc.provider)
            assertEquals("Requested provider line", doc.lines.single().text)
        }

    @Test
    fun fetchLyrics_repairsSyllableFragmentedWordSyncUsingLrcLibReference() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 0L, active, maxObserved) {
                                Result.success(
                                    "[00:04.54] <00:04.54>Ha <00:04.77>ri- <00:04.87>ha <00:05.18>ri <00:05.50>ber <00:05.80>u <00:06.07>lang\n" +
                                        "[00:06.90] <00:06.90>Mis <00:07.12>te <00:07.30>ri <00:07.57>le <00:07.83>nyap <00:08.09>se <00:08.41>nang",
                                )
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 0L, active, maxObserved) {
                                Result.success("[00:04.46] Hari-hari berulang\n[00:06.76] Misteri lenyap senang")
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.SIMPMUSIC, doc.provider)
            assertTrue(doc.isWordSynced)
            assertEquals("Hari-hari berulang", doc.lines[0].text)
            assertEquals(listOf("Hari-hari ", "berulang"), doc.lines[0].words.map { it.text })
        }

    @Test
    fun fetchLyrics_fallsBackToPlainWhenNoProviderHasSynced() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.LRCLIB, 10L, active, maxObserved) {
                                Result.failure(IllegalStateException("404"))
                            },
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 10L, active, maxObserved) {
                                Result.success("Plain text lyric")
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack)
            assertTrue(doc is LyricsDocument.Plain)
            assertEquals("Plain text lyric", (doc as LyricsDocument.Plain).text)
        }

    @Test
    fun fetchLyrics_returnsUnavailableWhenAllProvidersFail() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.LRCLIB, 0L, active, maxObserved) {
                                Result.failure(IllegalStateException("Network error"))
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack)
            assertTrue(doc is LyricsDocument.Unavailable)
        }

    @Test
    fun fetchLyrics_hedgesSlowPrimaryWithinMaxTwoConcurrentRequests() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val hedgeCalls = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 500L, active, maxObserved) {
                                Result.success("[00:05.00]Slow line")
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 20L, active, maxObserved) {
                                hedgeCalls.incrementAndGet()
                                Result.success("[00:05.00] <00:05.00>Fast <00:05.40>hedge")
                            },
                            FakeProvider(LyricsProviderId.KUGOU, 10L, active, maxObserved) {
                                error("Third provider should not be called after hedged word-sync succeeds")
                            },
                        ),
                    maxConcurrentRequests = 2,
                    hedgeDelayMs = 150L,
                )

            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.LRCLIB, doc.provider)
            assertEquals(1, hedgeCalls.get())
            assertTrue(maxObserved.get() in 1..2)
        }

    @Test
    fun fetchLyrics_fastCleanWordSyncShortCircuitsHedgedProvider() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 20L, active, maxObserved) {
                                Result.success("[00:05.00] <00:05.00>Instant <00:05.40>clean")
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 10L, active, maxObserved) {
                                error("Fast clean word-sync within hedge delay should short-circuit hedged call")
                            },
                        ),
                    maxConcurrentRequests = 2,
                    hedgeDelayMs = 280L,
                )

            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.SIMPMUSIC, doc.provider)
        }

    @Test
    fun fetchLyrics_rejectsDurationMismatchedSyncedLyricsInFavorOfValidProvider() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 10L, active, maxObserved) {
                                // sampleTrack durationSeconds is 210s; 08:20 (500s) is severely mismatched
                                Result.success("[08:20.00] <08:20.00>Wrong <08:20.50>song")
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 10L, active, maxObserved) {
                                Result.success("[00:12.00]Accurate track lyrics")
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.LRCLIB, doc.provider)
            assertEquals("Accurate track lyrics", doc.lines.single().text)
        }

    @Test
    fun fetchLyrics_withPreferredCleanWordSyncDoesNotQueryReferenceProviderOrModifyCjkTokens() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 0L, active, maxObserved) {
                                Result.success("[00:01.00]<00:01.00>夜<00:01.20>に<00:01.40>駆<00:01.60>け<00:01.80>る")
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 0L, active, maxObserved) {
                                error("LRCLIB should not be queried for already-clean preferred word-sync")
                            },
                        ),
                )

            val doc = adapter.fetchLyrics(sampleTrack, preferredProvider = LyricsProviderId.SIMPMUSIC) as LyricsDocument.Synced
            assertEquals("夜に駆ける", doc.lines.single().text)
            assertEquals(listOf("夜", "に", "駆", "け", "る"), doc.lines.single().words.map { it.text })
        }

    @Test
    fun fetchLyrics_longerWrongSongDocumentDoesNotOutscoreIdentityMatchingDocument() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)
            val wrongSongLines =
                (0..11).joinToString("\n") { index ->
                    val second = 5 + index * 13
                    val minute = second / 60
                    "[%02d:%02d.00]Unrelated words about a different story".format(minute, second % 60)
                }
            val adapter =
                ArchiveTuneLyricsAdapter(
                    providers =
                        listOf(
                            FakeProvider(LyricsProviderId.SIMPMUSIC, 10L, active, maxObserved) {
                                // Longer document for a different song, still within duration tolerance.
                                Result.success(wrongSongLines)
                            },
                            FakeProvider(LyricsProviderId.LRCLIB, 10L, active, maxObserved) {
                                Result.success("[00:04.00]Sample song begins to shine\n[00:06.00]More words follow here")
                            },
                        ),
                )
            val doc = adapter.fetchLyrics(sampleTrack) as LyricsDocument.Synced
            assertEquals(LyricsProviderId.LRCLIB, doc.provider)
            assertEquals("Sample song begins to shine", doc.lines.first().text)
        }

    @Test
    fun extractCleanReferenceTexts_excludesVocabularyFromDocumentsFailingIdentityCheck() {
        val adapter = ArchiveTuneLyricsAdapter(providers = emptyList())
        val correctDoc =
            LyricsDocument.Synced(
                provider = LyricsProviderId.LRCLIB,
                lines =
                    listOf(
                        SyncedLyricLine(4_000, "Sample song begins to shine"),
                        SyncedLyricLine(6_000, "Bright and clear tonight"),
                    ),
            )
        val wrongDoc =
            LyricsDocument.Synced(
                provider = LyricsProviderId.KUGOU,
                lines =
                    listOf(
                        SyncedLyricLine(4_000, "Dancing shadows cross the floor"),
                        SyncedLyricLine(6_000, "Whisper secrets evermore"),
                    ),
            )

        val refs = adapter.extractCleanReferenceTexts(listOf(wrongDoc, correctDoc), sampleTrack)

        assertTrue("Expected identity-matching document to contribute vocabulary", refs.contains("Sample song begins to shine"))
        assertTrue(
            "Expected identity-failing document to be excluded from repair vocabulary",
            refs.none { it.contains("Dancing shadows") },
        )
    }

    @Test
    fun extractCleanReferenceTexts_keepsAllDocumentsWhenNoDocumentMatchesTrackIdentity() {
        val adapter = ArchiveTuneLyricsAdapter(providers = emptyList())
        val firstDoc =
            LyricsDocument.Synced(
                provider = LyricsProviderId.SIMPMUSIC,
                lines = listOf(SyncedLyricLine(4_000, "Some other lyric line here")),
            )
        val secondDoc =
            LyricsDocument.Synced(
                provider = LyricsProviderId.KUGOU,
                lines = listOf(SyncedLyricLine(4_000, "Another neutral lyric line here")),
            )

        val refs = adapter.extractCleanReferenceTexts(listOf(firstDoc, secondDoc), sampleTrack)

        assertTrue(refs.contains("Some other lyric line here"))
        assertTrue(refs.contains("Another neutral lyric line here"))
    }
}
