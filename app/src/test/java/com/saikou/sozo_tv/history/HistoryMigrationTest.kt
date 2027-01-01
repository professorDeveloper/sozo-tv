package com.saikou.sozo_tv.history

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.saikou.sozo_tv.data.local.database.MIGRATION_2_3
import com.saikou.sozo_tv.data.local.database.MIGRATION_3_4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class HistoryMigrationTest {
    private val film = "sv:films\u0001https://films.test/one"
    private val folded = "sv:films\u0001film::https://films.test/one"

    /** session -> (link, watchedAt), changed by the statements the migration runs. */
    private fun migrate(vararg rows: Triple<String, String?, Long>): Pair<List<String>, Map<String, Long>> {
        val table = rows.associateTo(linkedMapOf()) { it.first to (it.second to it.third) }
        val statements = mutableListOf<String>()
        fun cursor(): Cursor {
            val all = table.entries.toList()
            var at = -1
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
                when (method.name) {
                    "moveToNext" -> ++at < all.size
                    "getString" -> if (args[0] == 0) all[at].key else all[at].value.first
                    "getLong" -> all[at].value.second
                    else -> null
                }
            } as Cursor
        }
        val db = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, method, args ->
            when (method.name) {
                "query" -> cursor()
                "execSQL" -> {
                    val sql = args[0] as String
                    val values = (args.getOrNull(1) as? Array<*>).orEmpty()
                    statements += sql
                    if (sql.startsWith("DELETE")) table.remove(values[0])
                    if (sql.startsWith("UPDATE")) {
                        val to = values[0] as String
                        check(to !in table) { "two rows would share a primary key" }
                        table[to] = table.remove(values[1])!!
                    }
                    null
                }
                else -> null
            }
        } as SupportSQLiteDatabase
        MIGRATION_2_3.migrate(db)
        return statements to table.mapValues { it.value.second }
    }

    @Test fun `the film saved under three sets of links becomes the one watched last`() {
        val (statements, rows) = migrate(
            Triple("sv:films\u0001direct::old", film, 10),
            Triple("sv:films\u0001direct::newest", film, 30),
            Triple("sv:films\u0001direct::middle", film, 20),
        )
        assertEquals(mapOf(folded to 30L), rows)
        assertTrue(statements.none { "DROP" in it || "CREATE" in it })
    }

    @Test fun `everything else is left as it was`() {
        val rows = arrayOf(
            Triple("sv:films\u0001s1", "sv:films\u0001https://films.test/show", 1L),
            Triple("sv:films\u0001s2", "sv:films\u0001https://films.test/show", 2L),
            Triple("cs:Plugin\u0001direct::data", "cs:Plugin\u0001https://plugin.test", 3L),
            Triple("sv:films\u0001direct::homeless", null, 4L),
        )
        assertEquals(rows.associate { it.first to it.third }, migrate(*rows).second)
    }

    @Test fun `what follows an episode is unknown for the rows there were`() {
        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, _, args ->
            statements += args[0] as String
            null
        } as SupportSQLiteDatabase
        MIGRATION_3_4.migrate(db)
        assertEquals(
            listOf(
                "ALTER TABLE watch_history ADD COLUMN nextEpisode INTEGER",
                "ALTER TABLE watch_history ADD COLUMN nextSeason INTEGER",
                "ALTER TABLE watch_history ADD COLUMN nextInSeason INTEGER",
                "ALTER TABLE watch_history ADD COLUMN isFinale INTEGER NOT NULL DEFAULT 0",
            ),
            statements,
        )
    }

    @Test fun `the new columns are added empty`() {
        val (statements, _) = migrate()
        assertEquals(
            listOf(
                "ALTER TABLE watch_history ADD COLUMN episodeNumber INTEGER",
                "ALTER TABLE watch_history ADD COLUMN episodeLabel TEXT",
            ),
            statements,
        )
    }
}
