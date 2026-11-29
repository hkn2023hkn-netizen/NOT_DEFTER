package com.hakan.notdefteri.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

/** Notların ve görevlerin tutulduğu yerel SQLite veritabanı. */
class Db(context: Context) : SQLiteOpenHelper(context, "notdefteri.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE items (
                id INTEGER PRIMARY KEY,
                type TEXT NOT NULL,
                title TEXT NOT NULL DEFAULT '',
                content TEXT NOT NULL DEFAULT '',
                photos TEXT NOT NULL DEFAULT '[]',
                due_at INTEGER,
                remind_before INTEGER NOT NULL DEFAULT 0,
                alarm_at_due INTEGER NOT NULL DEFAULT 1,
                done INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                favorite INTEGER NOT NULL DEFAULT 0,
                locked INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER,
                archived INTEGER NOT NULL DEFAULT 0,
                audios TEXT NOT NULL DEFAULT '[]',
                voice INTEGER NOT NULL DEFAULT 0,
                files TEXT NOT NULL DEFAULT '[]',
                depot_id INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        createDepots(db)
    }

    /** Depolar tablosu ve eski sürümlerden gelen varsayılan "DEPO". */
    private fun createDepots(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS depots (
                id INTEGER PRIMARY KEY,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("INSERT OR IGNORE INTO depots (id, name, created_at) VALUES (0, 'DEPO', ${System.currentTimeMillis()})")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Sürüm 3: DEPO ve sesli notlar
            db.execSQL("ALTER TABLE items ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE items ADD COLUMN audios TEXT NOT NULL DEFAULT '[]'")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE items ADD COLUMN voice INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE items ADD COLUMN files TEXT NOT NULL DEFAULT '[]'")
        }
        if (oldVersion < 5) {
            // Sürüm 3.9: birden çok depo. Eski DEPO'daki notlar 0 numaralı depoda kalır.
            db.execSQL("ALTER TABLE items ADD COLUMN depot_id INTEGER NOT NULL DEFAULT 0")
            createDepots(db)
        }
    }

    fun allDepots(): List<Depot> = readableDatabase.query("depots", null, null, null, null, null, "created_at, id").use { c ->
        buildList {
            while (c.moveToNext()) add(
                Depot(
                    id = c.getInt(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                )
            )
        }
    }

    fun putDepot(depot: Depot) {
        val values = ContentValues().apply {
            put("id", depot.id)
            put("name", depot.name)
            put("created_at", depot.createdAt)
        }
        writableDatabase.insertWithOnConflict("depots", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeDepot(id: Int) {
        writableDatabase.delete("depots", "id = ?", arrayOf(id.toString()))
    }

    fun all(): List<Item> = readableDatabase.query("items", null, null, null, null, null, null).use { c ->
        buildList { while (c.moveToNext()) add(c.toItem()) }
    }

    fun put(item: Item) {
        writableDatabase.insertWithOnConflict("items", null, item.toValues(), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun putAll(items: List<Item>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { db.insertWithOnConflict("items", null, it.toValues(), SQLiteDatabase.CONFLICT_REPLACE) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun remove(id: Int) {
        writableDatabase.delete("items", "id = ?", arrayOf(id.toString()))
    }

    private fun Item.toValues() = ContentValues().apply {
        put("id", id)
        put("type", type.name)
        put("title", title)
        put("content", content)
        put("photos", JSONArray(photos).toString())
        if (dueAt != null) put("due_at", dueAt) else putNull("due_at")
        put("remind_before", remindBeforeMinutes)
        put("alarm_at_due", if (alarmAtDue) 1 else 0)
        put("done", if (done) 1 else 0)
        put("created_at", createdAt)
        put("updated_at", updatedAt)
        put("pinned", if (pinned) 1 else 0)
        put("favorite", if (favorite) 1 else 0)
        put("locked", if (locked) 1 else 0)
        if (deletedAt != null) put("deleted_at", deletedAt) else putNull("deleted_at")
        put("archived", if (archived) 1 else 0)
        put("audios", JSONArray(audios).toString())
        put("voice", if (voice) 1 else 0)
        put("files", JSONArray(files).toString())
        put("depot_id", depotId)
    }

    private fun Cursor.toItem(): Item {
        fun col(name: String) = getColumnIndexOrThrow(name)
        fun longOrNull(name: String) = if (isNull(col(name))) null else getLong(col(name))
        val photosJson = JSONArray(getString(col("photos")))
        val audiosJson = JSONArray(getString(col("audios")))
        val filesJson = JSONArray(getString(col("files")))
        return Item(
            id = getInt(col("id")),
            type = runCatching { ItemType.valueOf(getString(col("type"))) }.getOrDefault(ItemType.NOTE),
            title = getString(col("title")),
            content = getString(col("content")),
            photos = List(photosJson.length()) { photosJson.getString(it) },
            dueAt = longOrNull("due_at"),
            remindBeforeMinutes = getInt(col("remind_before")),
            alarmAtDue = getInt(col("alarm_at_due")) == 1,
            done = getInt(col("done")) == 1,
            createdAt = getLong(col("created_at")),
            updatedAt = getLong(col("updated_at")),
            pinned = getInt(col("pinned")) == 1,
            favorite = getInt(col("favorite")) == 1,
            locked = getInt(col("locked")) == 1,
            deletedAt = longOrNull("deleted_at"),
            archived = getInt(col("archived")) == 1,
            audios = List(audiosJson.length()) { audiosJson.getString(it) },
            voice = getInt(col("voice")) == 1,
            files = List(filesJson.length()) { filesJson.getString(it) },
            depotId = getInt(col("depot_id")),
        )
    }
}
