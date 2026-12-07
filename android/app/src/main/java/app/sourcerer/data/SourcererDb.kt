package app.sourcerer.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [ItemEntity::class, SoldEntity::class], version = 1, exportSchema = true)
abstract class SourcererDb : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun soldDao(): SoldDao

    companion object {
        const val DATABASE_NAME = "sourcerer.db"
    }
}
