package app.sourcerer.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.sourcerer.domain.HistorySource
import app.sourcerer.domain.SoldRow

@Entity(tableName = "sold_history", indices = [Index(value = ["itemId"], unique = true)])
data class SoldEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String,
    val price: Double,
    val soldAt: Long?,
    val source: HistorySource,
    // SQLite permits multiple NULLs in a unique index: imports have no linked app item.
    val itemId: String? = null,
)

internal fun SoldEntity.toSoldRow(): SoldRow = SoldRow(
    title = title,
    category = category,
    price = price,
    soldAt = soldAt,
    source = source,
)
