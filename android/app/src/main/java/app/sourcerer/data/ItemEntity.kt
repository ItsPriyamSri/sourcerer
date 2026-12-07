package app.sourcerer.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import app.sourcerer.domain.Item
import app.sourcerer.domain.ItemStatus
import kotlinx.serialization.encodeToString

@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val photoPath: String?,
    val note: String?,
    val identificationJson: String,
    val compsJson: String,
    val priceJson: String,
    val verdictJson: String?,
    val costJson: String,
    val buyPrice: Double?,
    val listingJson: String?,
    val status: ItemStatus,
    val soldFor: Double?,
    val soldAt: Long?,
    val ranJson: String,
)

internal fun Item.toEntity(): ItemEntity = ItemEntity(
    id = id,
    createdAt = createdAt,
    photoPath = photoPath,
    note = note,
    identificationJson = storageJson.encodeToString(identification),
    compsJson = storageJson.encodeToString(comps),
    priceJson = storageJson.encodeToString(price),
    verdictJson = verdict?.let { storageJson.encodeToString(it) },
    costJson = storageJson.encodeToString(cost),
    buyPrice = buyPrice,
    listingJson = listing?.let { storageJson.encodeToString(it) },
    status = status,
    soldFor = soldFor,
    soldAt = soldAt,
    ranJson = storageJson.encodeToString(ran),
)

internal fun ItemEntity.toItem(): Item = Item(
    id = id,
    createdAt = createdAt,
    photoPath = photoPath,
    note = note,
    identification = storageJson.decodeFromString(identificationJson),
    comps = storageJson.decodeFromString(compsJson),
    price = storageJson.decodeFromString(priceJson),
    verdict = verdictJson?.let { storageJson.decodeFromString(it) },
    cost = storageJson.decodeFromString(costJson),
    buyPrice = buyPrice,
    listing = listingJson?.let { storageJson.decodeFromString(it) },
    status = status,
    soldFor = soldFor,
    soldAt = soldAt,
    ran = storageJson.decodeFromString(ranJson),
)
