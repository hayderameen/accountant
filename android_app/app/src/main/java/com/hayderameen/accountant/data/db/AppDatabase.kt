package com.hayderameen.accountant.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AccountRow::class,
        CategoryRow::class,
        PartyRow::class,
        TxnRow::class,
        LoanRow::class,
        ObligationRow::class,
        PaymentBackRow::class,
        AutomationRow::class,
        OutboxOp::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "accountant.db")
                // Everything is mirrored from the server, so a schema change can
                // safely rebuild the cache and pull again (pending changes aside).
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
