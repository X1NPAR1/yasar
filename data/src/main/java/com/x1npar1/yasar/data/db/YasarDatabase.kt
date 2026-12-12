package com.x1npar1.yasar.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        MessageEntity::class, TaskLogEntity::class, MacroEntity::class,
        AliasEntity::class, MemoryEntity::class, UsageEventEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class YasarDatabase : RoomDatabase() {
    abstract fun messages(): MessageDao

    abstract fun tasks(): TaskLogDao

    abstract fun macros(): MacroDao

    abstract fun aliases(): AliasDao

    abstract fun memory(): MemoryDao

    abstract fun usage(): UsageDao
}

/** v2: messages are grouped into conversations; old messages land in conversation 0. */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE messages ADD COLUMN conversationId INTEGER NOT NULL DEFAULT 0")
        }
    }

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun db(
        @ApplicationContext ctx: Context,
    ): YasarDatabase = Room.databaseBuilder(ctx, YasarDatabase::class.java, "yasar.db").addMigrations(MIGRATION_1_2).build()

    @Provides fun messages(db: YasarDatabase) = db.messages()

    @Provides fun tasks(db: YasarDatabase) = db.tasks()

    @Provides fun macros(db: YasarDatabase) = db.macros()

    @Provides fun aliases(db: YasarDatabase) = db.aliases()

    @Provides fun memory(db: YasarDatabase) = db.memory()

    @Provides fun usage(db: YasarDatabase) = db.usage()
}
