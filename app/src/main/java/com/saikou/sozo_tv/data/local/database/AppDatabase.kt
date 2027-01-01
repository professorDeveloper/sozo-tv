package com.saikou.sozo_tv.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.saikou.sozo_tv.data.local.dao.ChannelDao
import com.saikou.sozo_tv.data.local.dao.CharacterDao
import com.saikou.sozo_tv.data.local.dao.MovieDao
import com.saikou.sozo_tv.data.local.dao.WatchHistoryDao
import com.saikou.sozo_tv.data.local.entity.AnimeBookmark
import com.saikou.sozo_tv.data.local.entity.ChannelsEntity
import com.saikou.sozo_tv.data.local.entity.CharacterEntity
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.HistoryIdentity

@Database(
    entities = [AnimeBookmark::class, CharacterEntity::class, WatchHistoryEntity::class, ChannelsEntity::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun movieDao(): MovieDao
    abstract fun tvDao(): ChannelDao
    abstract fun characterDao(): CharacterDao
    abstract fun watchHistoryDao(): WatchHistoryDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE watch_history ADD COLUMN providerId TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE watch_history ADD COLUMN episodeNumber INTEGER")
        db.execSQL("ALTER TABLE watch_history ADD COLUMN episodeLabel TEXT")
        val rows = buildList {
            db.query("SELECT session, categoryid, watchedAt FROM watch_history").use {
                while (it.moveToNext()) add(SavedSession(it.getString(0), it.getString(1), it.getLong(2)))
            }
        }
        val (dropped, renamed) = foldSavedLinks(rows)
        dropped.forEach { db.execSQL("DELETE FROM watch_history WHERE session = ?", arrayOf(it)) }
        renamed.forEach { (from, to) ->
            db.execSQL("UPDATE watch_history SET session = ? WHERE session = ?", arrayOf(to, from))
        }
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE watch_history ADD COLUMN nextEpisode INTEGER")
        db.execSQL("ALTER TABLE watch_history ADD COLUMN nextSeason INTEGER")
        db.execSQL("ALTER TABLE watch_history ADD COLUMN nextInSeason INTEGER")
        db.execSQL("ALTER TABLE watch_history ADD COLUMN isFinale INTEGER NOT NULL DEFAULT 0")
    }
}

internal data class SavedSession(val session: String, val link: String?, val watchedAt: Long)

/**
 * Films used to be saved under their links, a new row each time those changed. Which rows to
 * drop, and what to call the ones that stay: the last watched of each film, with its position.
 */
internal fun foldSavedLinks(rows: List<SavedSession>): Pair<List<String>, Map<String, String>> {
    val dropped = mutableListOf<String>()
    val renamed = mutableMapOf<String, String>()
    rows.groupBy { HistoryIdentity.currentSession(it.session, it.link) }.forEach { (session, same) ->
        val kept = same.maxBy { it.watchedAt }
        (same - kept).mapTo(dropped) { it.session }
        if (kept.session != session) renamed[kept.session] = session
    }
    return dropped to renamed
}
