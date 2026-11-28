package com.supernova.meydan.data.local

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * The phone's local database: an offline copy of what the server (MySQL)
 * has for this user, plus anything created offline that is waiting to upload.
 * Every screen reads from here, so the app works without internet.
 *
 * Tables mirror the MySQL ones (backend/meydan.sql) with extra sync columns:
 * local_id (phone's key), server_id (MySQL id, null until uploaded),
 * client_uuid and sync_state (see SyncState in Models.kt).
 */
class MeydanDb private constructor(context: Context) :
    SQLiteOpenHelper(context, "meydan.db", null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE venues (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                server_id INTEGER UNIQUE,
                client_uuid TEXT,
                owner_id INTEGER NOT NULL,
                owner_name TEXT,
                name TEXT NOT NULL,
                sport TEXT NOT NULL,
                description TEXT,
                address TEXT NOT NULL,
                area TEXT,
                city TEXT,
                latitude REAL,
                longitude REAL,
                pitch_size TEXT,
                surface TEXT,
                courts INTEGER NOT NULL DEFAULT 1,
                facilities TEXT NOT NULL DEFAULT '',
                price_standard INTEGER NOT NULL,
                price_peak INTEGER,
                peak_start TEXT,
                peak_end TEXT,
                slot_minutes INTEGER NOT NULL DEFAULT 60,
                cover_photo_url TEXT,
                rating_avg REAL NOT NULL DEFAULT 0,
                rating_count INTEGER NOT NULL DEFAULT 0,
                is_active INTEGER NOT NULL DEFAULT 1,
                sync_state INTEGER NOT NULL DEFAULT 0,
                sync_error TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE venue_photos (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                server_id INTEGER UNIQUE,
                venue_local_id INTEGER NOT NULL,
                url TEXT,
                local_path TEXT,
                position INTEGER NOT NULL DEFAULT 0,
                client_uuid TEXT,
                sync_state INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE venue_hours (
                venue_local_id INTEGER NOT NULL,
                day_of_week INTEGER NOT NULL,
                open_time TEXT NOT NULL,
                close_time TEXT NOT NULL,
                PRIMARY KEY (venue_local_id, day_of_week)
            )"""
        )
        db.execSQL(
            """CREATE TABLE venue_blocked_dates (
                venue_local_id INTEGER NOT NULL,
                blocked_date TEXT NOT NULL,
                PRIMARY KEY (venue_local_id, blocked_date)
            )"""
        )
        db.execSQL(
            """CREATE TABLE bookings (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                server_id INTEGER UNIQUE,
                client_uuid TEXT NOT NULL UNIQUE,
                venue_id INTEGER NOT NULL,
                venue_name TEXT NOT NULL,
                venue_sport TEXT NOT NULL,
                venue_address TEXT NOT NULL,
                venue_cover_photo_url TEXT,
                player_id INTEGER NOT NULL,
                player_name TEXT NOT NULL,
                player_phone TEXT,
                owner_id INTEGER NOT NULL,
                owner_name TEXT NOT NULL,
                owner_phone TEXT,
                court_no INTEGER NOT NULL,
                start_at TEXT NOT NULL,
                end_at TEXT NOT NULL,
                players INTEGER NOT NULL,
                note TEXT,
                total_price INTEGER NOT NULL,
                status TEXT NOT NULL,
                decline_reason TEXT,
                responded_at TEXT,
                cancelled_at TEXT,
                review_id INTEGER,
                created_at TEXT NOT NULL,
                sync_state INTEGER NOT NULL DEFAULT 0,
                sync_error TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE reviews (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                server_id INTEGER UNIQUE,
                client_uuid TEXT NOT NULL UNIQUE,
                booking_server_id INTEGER,
                booking_local_id INTEGER,
                venue_id INTEGER NOT NULL,
                player_id INTEGER NOT NULL,
                player_name TEXT NOT NULL,
                ground_rating INTEGER NOT NULL,
                owner_rating INTEGER NOT NULL,
                tags TEXT NOT NULL DEFAULT '',
                comment TEXT,
                photos TEXT NOT NULL DEFAULT '',
                created_at TEXT NOT NULL,
                sync_state INTEGER NOT NULL DEFAULT 0,
                sync_error TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE review_photos (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                review_local_id INTEGER NOT NULL,
                local_path TEXT NOT NULL,
                client_uuid TEXT NOT NULL,
                sync_state INTEGER NOT NULL DEFAULT 1
            )"""
        )
        db.execSQL(
            """CREATE TABLE saved_venues (
                venue_id INTEGER PRIMARY KEY,
                saved INTEGER NOT NULL DEFAULT 1,
                sync_state INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE notifications (
                id INTEGER PRIMARY KEY,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                ref_id INTEGER,
                is_read INTEGER NOT NULL DEFAULT 0,
                created_at TEXT NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX ix_bookings_player ON bookings (player_id, start_at)")
        db.execSQL("CREATE INDEX ix_bookings_owner ON bookings (owner_id, start_at)")
        db.execSQL("CREATE INDEX ix_reviews_venue ON reviews (venue_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Everything here is a copy of the server, so the simplest upgrade is a
        // fresh start; the next sync downloads it all again.
        listOf("venues", "venue_photos", "venue_hours", "venue_blocked_dates", "bookings",
            "reviews", "review_photos", "saved_venues", "notifications").forEach {
            db.execSQL("DROP TABLE IF EXISTS $it")
        }
        onCreate(db)
    }

    /** Log out: empty every table (the next user starts clean). */
    fun clearAll() {
        val db = writableDatabase
        listOf("venues", "venue_photos", "venue_hours", "venue_blocked_dates", "bookings",
            "reviews", "review_photos", "saved_venues", "notifications").forEach {
            db.delete(it, null, null)
        }
    }

    companion object {
        private const val VERSION = 1

        @Volatile
        private var instance: MeydanDb? = null

        fun init(context: Context) {
            if (instance == null) instance = MeydanDb(context.applicationContext)
        }

        /** The open database. MeydanApp calls init() at start-up. */
        val db: SQLiteDatabase get() = instance!!.writableDatabase

        fun clearAll() = instance?.clearAll()
    }
}

// ---- cursor helpers used by the DAOs ----------------------------------------

fun Cursor.str(col: String): String? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getString(it) }
fun Cursor.string(col: String): String = getString(getColumnIndexOrThrow(col))
fun Cursor.int(col: String): Int = getInt(getColumnIndexOrThrow(col))
fun Cursor.intOrNull(col: String): Int? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getInt(it) }
fun Cursor.long(col: String): Long = getLong(getColumnIndexOrThrow(col))
fun Cursor.longOrNull(col: String): Long? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getLong(it) }
fun Cursor.double(col: String): Double = getDouble(getColumnIndexOrThrow(col))
fun Cursor.doubleOrNull(col: String): Double? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getDouble(it) }

/** Run a query and map every row. */
fun <T> SQLiteDatabase.list(sql: String, args: Array<String> = emptyArray(), map: (Cursor) -> T): List<T> =
    rawQuery(sql, args).use { c ->
        val out = ArrayList<T>(c.count)
        while (c.moveToNext()) out.add(map(c))
        out
    }

fun <T> SQLiteDatabase.first(sql: String, args: Array<String> = emptyArray(), map: (Cursor) -> T): T? =
    list(sql, args, map).firstOrNull()

fun SQLiteDatabase.count(sql: String, args: Array<String> = emptyArray()): Int =
    rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

/** ContentValues builder: cv("name" to "x", "price" to 3000) */
fun cv(vararg pairs: Pair<String, Any?>): ContentValues = ContentValues().apply {
    for ((k, v) in pairs) {
        when (v) {
            null -> putNull(k)
            is String -> put(k, v)
            is Int -> put(k, v)
            is Long -> put(k, v)
            is Double -> put(k, v)
            is Boolean -> put(k, if (v) 1 else 0)
            else -> put(k, v.toString())
        }
    }
}
