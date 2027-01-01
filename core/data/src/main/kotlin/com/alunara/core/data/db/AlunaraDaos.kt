package com.alunara.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue_items ORDER BY positionIndex ASC")
    suspend fun getOrderedQueue(): List<QueueItemEntity>

    @Query("SELECT * FROM playback_snapshot WHERE id = 1")
    suspend fun getSnapshot(): PlaybackSnapshotEntity?

    @Query("DELETE FROM queue_items")
    suspend fun clearQueueItems()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: PlaybackSnapshotEntity)

    @Transaction
    suspend fun replaceQueueAndSnapshot(
        items: List<QueueItemEntity>,
        snapshot: PlaybackSnapshotEntity,
    ) {
        clearQueueItems()
        if (items.isNotEmpty()) {
            insertQueueItems(items)
        }
        upsertSnapshot(snapshot)
    }
}

@Dao
interface HistoryDao {
    @Insert
    suspend fun insertHistory(entry: PlaybackHistoryEntity)

    @Query(
        "SELECT * FROM playback_history WHERE accountScope = :accountScope ORDER BY playedAtEpochMs DESC LIMIT :limit",
    )
    suspend fun getRecentHistory(
        accountScope: String,
        limit: Int,
    ): List<PlaybackHistoryEntity>

    @Query(
        """
        DELETE FROM playback_history
        WHERE accountScope = :accountScope AND id NOT IN (
            SELECT id FROM playback_history
            WHERE accountScope = :accountScope
            ORDER BY playedAtEpochMs DESC
            LIMIT :keepCount
        )
        """,
    )
    suspend fun pruneExcess(
        accountScope: String,
        keepCount: Int,
    )

    @Query("DELETE FROM playback_history WHERE accountScope = :accountScope")
    suspend fun clearAccountScope(accountScope: String)
}

@Dao
interface FavoritesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(entry: LocalFavoriteEntity)

    @Query("DELETE FROM local_favorites WHERE trackId = :trackId AND accountScope = :accountScope")
    suspend fun removeFavorite(
        trackId: String,
        accountScope: String,
    )

    // PF7: bounded like the history query pattern (ResourceBudgetPolicy.DEFAULT_HISTORY_LIMIT = 200).
    // Unbounded favorites loads on 1 GB TV hardware stall restore/startup; the 200 most-recent
    // entries cover both the favorites screen and the merged favorite-id set.
    @Query("SELECT * FROM local_favorites WHERE accountScope = :accountScope ORDER BY addedAtEpochMs DESC LIMIT 200")
    suspend fun getFavorites(accountScope: String): List<LocalFavoriteEntity>

    // Membership probe used by isFavorite(): must NOT go through the LIMIT 200 listing above,
    // otherwise favorites beyond the most-recent 200 read as "not favorite" (dead star icon) and
    // toggleFavorite() would insert a duplicate row for a track that is already favorited.
    @Query("SELECT COUNT(*) FROM local_favorites WHERE trackId = :trackId AND accountScope = :accountScope")
    suspend fun isFavorite(
        trackId: String,
        accountScope: String,
    ): Int

    @Query("DELETE FROM local_favorites WHERE accountScope = :accountScope")
    suspend fun clearAccountScope(accountScope: String)
}

@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId")
    suspend fun getEntry(trackId: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE expiresAtEpochMs <= :nowEpochMs")
    suspend fun deleteExpired(nowEpochMs: Long)

    @Query(
        """
        DELETE FROM lyrics_cache WHERE trackId NOT IN (
            SELECT trackId FROM lyrics_cache
            ORDER BY fetchedAtEpochMs DESC
            LIMIT :keepCount
        )
        """,
    )
    suspend fun deleteOldest(keepCount: Int)
}
