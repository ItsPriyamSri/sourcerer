package app.sourcerer.data

import androidx.room.withTransaction
import app.sourcerer.domain.HistorySource
import app.sourcerer.domain.Item
import app.sourcerer.domain.ItemStatus
import app.sourcerer.domain.SoldRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface ItemRepository {
    fun items(): Flow<List<Item>>
    suspend fun get(id: String): Item?
    suspend fun save(item: Item)
    suspend fun markSold(id: String, price: Double, at: Long)
    suspend fun history(): List<SoldRow>
    suspend fun importSold(rows: List<SoldRow>)
}

class RoomItemRepository(private val db: SourcererDb) : ItemRepository {
    private val items = db.itemDao()
    private val sold = db.soldDao()

    override fun items(): Flow<List<Item>> = items.items().map { rows -> rows.map { it.toItem() } }

    override suspend fun get(id: String): Item? = items.get(id)?.toItem()

    override suspend fun save(item: Item) {
        db.withTransaction { saveInTransaction(item) }
    }

    override suspend fun markSold(id: String, price: Double, at: Long) {
        requireSalePrice(price)
        db.withTransaction {
            val item = requireNotNull(items.get(id)) { "No item with id: $id" }.toItem()
            saveInTransaction(item.copy(status = ItemStatus.SOLD, soldFor = price, soldAt = at))
        }
    }

    override suspend fun history(): List<SoldRow> = sold.history().map { it.toSoldRow() }

    override suspend fun importSold(rows: List<SoldRow>) {
        // Validate the whole batch before writing anything. Imports cannot impersonate APP evidence.
        val entities = rows.map { row ->
            requireSalePrice(row.price)
            SoldEntity(
                title = row.title,
                category = row.category,
                price = row.price,
                soldAt = row.soldAt,
                source = HistorySource.CSV,
            )
        }
        db.withTransaction { sold.upsert(entities) }
    }

    /** Caller holds the transaction across both tables, including the existing-history lookup. */
    private suspend fun saveInTransaction(item: Item) {
        if (item.status != ItemStatus.SOLD) {
            items.upsert(item.copy(soldFor = null, soldAt = null).toEntity())
            sold.deleteForItem(item.id)
            return
        }

        val price = requireNotNull(item.soldFor) { "A sold item must have a sale price" }
        requireSalePrice(price)
        items.upsert(item.toEntity())
        sold.upsert(
            SoldEntity(
                id = sold.forItem(item.id)?.id ?: 0,
                itemId = item.id,
                title = item.identification.title,
                category = item.identification.category,
                price = price,
                soldAt = item.soldAt,
                source = HistorySource.APP,
            ),
        )
    }
}

private fun requireSalePrice(price: Double) {
    require(price.isFinite() && price > 0.0) { "Sale price must be finite and positive" }
}
