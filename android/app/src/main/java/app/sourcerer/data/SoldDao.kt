package app.sourcerer.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface SoldDao {
    @Query("SELECT * FROM sold_history ORDER BY soldAt DESC, id DESC")
    suspend fun history(): List<SoldEntity>

    @Query("SELECT * FROM sold_history WHERE itemId = :itemId")
    suspend fun forItem(itemId: String): SoldEntity?

    @Upsert
    suspend fun upsert(row: SoldEntity)

    @Upsert
    suspend fun upsert(rows: List<SoldEntity>)

    @Query("DELETE FROM sold_history WHERE itemId = :itemId AND source = 'APP'")
    suspend fun deleteForItem(itemId: String)
}
