package com.supernova.meydan.data.local

import android.database.Cursor
import com.supernova.meydan.data.Hours
import com.supernova.meydan.data.Photo
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.MeydanDb.Companion.db
import java.util.UUID

/** What the player searched for (Search box + Filters screen). */
data class VenueQuery(
    val text: String = "",
    val sports: Set<String> = emptySet(),
    val minPrice: Int? = null,
    val maxPrice: Int? = null,
    val facilities: Set<String> = emptySet(),
    val timeBand: String? = null,     // morning | afternoon | evening | night
    val sort: String = "rating",      // rating | price_asc | price_desc
)

/** Grounds in the local database. */
object VenueDao {

    // ------------------------------------------------------------- reading

    fun get(localId: Long): Venue? =
        db.first("SELECT * FROM venues WHERE local_id = ?", arrayOf(localId.toString())) { read(it) }?.withChildren()

    fun getByServerId(serverId: Int): Venue? =
        db.first("SELECT * FROM venues WHERE server_id = ?", arrayOf(serverId.toString())) { read(it) }?.withChildren()

    /** Active grounds for players, best rated first. */
    fun allActive(): List<Venue> =
        db.list("SELECT * FROM venues WHERE is_active = 1 AND server_id IS NOT NULL ORDER BY rating_avg DESC, rating_count DESC, name") { read(it) }
            .map { it.withChildren() }

    /** Offline search: same filters as the server's venues/list.php. */
    fun search(q: VenueQuery): List<Venue> {
        val where = mutableListOf("is_active = 1", "server_id IS NOT NULL")
        val args = mutableListOf<String>()
        if (q.text.isNotBlank()) {
            val terms = listOf(q.text.trim(), q.text.trim().trimEnd('s', 'S')).distinct()
            where += terms.joinToString(" OR ", "(", ")") {
                "name LIKE ? OR area LIKE ? OR address LIKE ? OR city LIKE ? OR REPLACE(sport, '_', ' ') LIKE ?"
            }
            terms.forEach { t -> repeat(5) { args += "%$t%" } }
        }
        if (q.sports.isNotEmpty()) {
            where += "sport IN (" + q.sports.joinToString(",") { "?" } + ")"
            args += q.sports
        }
        q.minPrice?.let { where += "price_standard >= ?"; args += it.toString() }
        q.maxPrice?.let { where += "price_standard <= ?"; args += it.toString() }
        val order = when (q.sort) {
            "price_asc" -> "price_standard ASC, name"
            "price_desc" -> "price_standard DESC, name"
            else -> "rating_avg DESC, rating_count DESC, name"
        }
        return db.list("SELECT * FROM venues WHERE ${where.joinToString(" AND ")} ORDER BY $order", args.toTypedArray()) { read(it) }
            .map { it.withChildren() }
            .filter { v -> q.facilities.all { it in v.facilities } }
            .filter { v -> q.timeBand == null || openDuring(v.hours, q.timeBand) }
    }

    /** The owner's own grounds, including ones not uploaded yet. */
    fun mine(ownerId: Int): List<Venue> =
        db.list("SELECT * FROM venues WHERE owner_id = ? ORDER BY is_active DESC, local_id DESC", arrayOf(ownerId.toString())) { read(it) }
            .map { it.withChildren() }

    fun countBySport(): Map<String, Int> =
        db.list("SELECT sport, COUNT(*) n FROM venues WHERE is_active = 1 AND server_id IS NOT NULL GROUP BY sport") {
            it.string("sport") to it.int("n")
        }.toMap()

    /** Grounds the owner created offline, waiting to upload. */
    fun pendingUploads(): List<Venue> =
        db.list("SELECT * FROM venues WHERE sync_state IN (${SyncState.NEW}, ${SyncState.EDITED})") { read(it) }.map { it.withChildren() }

    /** Photos waiting to upload whose ground already has a server id. */
    fun pendingPhotos(): List<Pair<Int, Photo>> =
        db.list(
            """SELECT p.*, v.server_id AS venue_server_id FROM venue_photos p
                 JOIN venues v ON v.local_id = p.venue_local_id
                WHERE p.sync_state = ${SyncState.NEW} AND v.server_id IS NOT NULL
                ORDER BY p.position"""
        ) { it.int("venue_server_id") to readPhoto(it) }

    // ------------------------------------------------------------- writing

    /**
     * Save a ground that came from the server. A ground with local changes
     * still waiting to upload is left alone (the phone's edit wins until sent).
     */
    fun upsertFromServer(v: Venue, ownerName: String? = null): Long {
        val sid = v.serverId!!
        val existing = db.first(
            "SELECT local_id, sync_state, owner_name FROM venues WHERE server_id = ? OR (client_uuid IS NOT NULL AND client_uuid = ?)",
            arrayOf(sid.toString(), v.clientUuid ?: "-")
        ) { Triple(it.long("local_id"), it.int("sync_state"), it.str("owner_name")) }

        if (existing != null && (existing.second == SyncState.NEW || existing.second == SyncState.EDITED)) {
            return existing.first
        }
        val values = cv(
            "server_id" to sid, "client_uuid" to v.clientUuid, "owner_id" to v.ownerId,
            "owner_name" to (ownerName ?: existing?.third),
            "name" to v.name, "sport" to v.sport, "description" to v.description,
            "address" to v.address, "area" to v.area, "city" to v.city,
            "latitude" to v.latitude, "longitude" to v.longitude,
            "pitch_size" to v.pitchSize, "surface" to v.surface, "courts" to v.courts,
            "facilities" to v.facilities.joinToString(","),
            "price_standard" to v.priceStandard, "price_peak" to v.pricePeak,
            "peak_start" to v.peakStart, "peak_end" to v.peakEnd, "slot_minutes" to v.slotMinutes,
            "cover_photo_url" to v.coverUrl, "rating_avg" to v.ratingAvg, "rating_count" to v.ratingCount,
            "is_active" to v.isActive, "sync_state" to SyncState.SYNCED, "sync_error" to null,
        )
        db.beginTransaction()
        try {
            val localId = if (existing == null) {
                db.insert("venues", null, values)
            } else {
                db.update("venues", values, "local_id = ?", arrayOf(existing.first.toString()))
                existing.first
            }
            saveChildren(localId, v.hours, v.blockedDates)
            // Server photos replace the synced ones; photos still uploading stay.
            db.delete("venue_photos", "venue_local_id = ? AND sync_state = ${SyncState.SYNCED}", arrayOf(localId.toString()))
            for (p in v.photos) {
                val uuid = p.clientUuid
                if (uuid != null) db.delete("venue_photos", "client_uuid = ?", arrayOf(uuid))
                db.insert("venue_photos", null, cv(
                    "server_id" to p.serverId, "venue_local_id" to localId, "url" to p.url,
                    "position" to p.position, "client_uuid" to uuid, "sync_state" to SyncState.SYNCED,
                ))
            }
            db.setTransactionSuccessful()
            return localId
        } finally {
            db.endTransaction()
        }
    }

    /** Owner publishes a new ground on the phone (uploaded later by the sync). */
    fun insertNew(v: Venue, photoPaths: List<String>): Long {
        db.beginTransaction()
        try {
            val localId = db.insert("venues", null, cv(
                "client_uuid" to UUID.randomUUID().toString(), "owner_id" to v.ownerId, "owner_name" to v.ownerName,
                "name" to v.name, "sport" to v.sport, "description" to v.description,
                "address" to v.address, "area" to v.area, "city" to v.city,
                "pitch_size" to v.pitchSize, "surface" to v.surface, "courts" to v.courts,
                "facilities" to v.facilities.joinToString(","),
                "price_standard" to v.priceStandard, "price_peak" to v.pricePeak,
                "peak_start" to v.peakStart, "peak_end" to v.peakEnd, "slot_minutes" to v.slotMinutes,
                "is_active" to true, "sync_state" to SyncState.NEW,
            ))
            saveChildren(localId, v.hours, v.blockedDates)
            photoPaths.forEachIndexed { i, path ->
                db.insert("venue_photos", null, cv(
                    "venue_local_id" to localId, "local_path" to path, "position" to i,
                    "client_uuid" to UUID.randomUUID().toString(), "sync_state" to SyncState.NEW,
                ))
            }
            db.setTransactionSuccessful()
            return localId
        } finally {
            db.endTransaction()
        }
    }

    fun setOwnerName(serverId: Int, name: String) {
        db.update("venues", cv("owner_name" to name), "server_id = ?", arrayOf(serverId.toString()))
    }

    /** The server accepted a ground the phone created: store its id. */
    fun markUploaded(localId: Long, serverVenue: Venue) {
        db.update("venues", cv("server_id" to serverVenue.serverId, "sync_state" to SyncState.SYNCED, "sync_error" to null),
            "local_id = ?", arrayOf(localId.toString()))
        upsertFromServer(serverVenue)
    }

    fun markFailed(localId: Long, error: String) {
        db.update("venues", cv("sync_state" to SyncState.FAILED, "sync_error" to error), "local_id = ?", arrayOf(localId.toString()))
    }

    fun markPhotoUploaded(photoLocalId: Long, serverId: Int, url: String) {
        db.update("venue_photos", cv("server_id" to serverId, "url" to url, "sync_state" to SyncState.SYNCED),
            "local_id = ?", arrayOf(photoLocalId.toString()))
    }

    fun markPhotoFailed(photoLocalId: Long) {
        db.update("venue_photos", cv("sync_state" to SyncState.FAILED), "local_id = ?", arrayOf(photoLocalId.toString()))
    }

    // ------------------------------------------------------------- helpers

    private fun saveChildren(localId: Long, hours: List<Hours>, blocked: List<String>) {
        db.delete("venue_hours", "venue_local_id = ?", arrayOf(localId.toString()))
        db.delete("venue_blocked_dates", "venue_local_id = ?", arrayOf(localId.toString()))
        hours.forEach {
            db.insert("venue_hours", null, cv("venue_local_id" to localId, "day_of_week" to it.day,
                "open_time" to it.open, "close_time" to it.close))
        }
        blocked.forEach { db.insert("venue_blocked_dates", null, cv("venue_local_id" to localId, "blocked_date" to it)) }
    }

    private fun Venue.withChildren(): Venue {
        val id = localId.toString()
        return copy(
            photos = db.list("SELECT * FROM venue_photos WHERE venue_local_id = ? ORDER BY position, local_id", arrayOf(id)) { readPhoto(it) },
            hours = db.list("SELECT * FROM venue_hours WHERE venue_local_id = ? ORDER BY day_of_week", arrayOf(id)) {
                Hours(it.int("day_of_week"), it.string("open_time"), it.string("close_time"))
            },
            blockedDates = db.list("SELECT blocked_date FROM venue_blocked_dates WHERE venue_local_id = ? ORDER BY blocked_date", arrayOf(id)) {
                it.string("blocked_date")
            },
        )
    }

    private fun readPhoto(c: Cursor) = Photo(
        localId = c.long("local_id"), serverId = c.intOrNull("server_id"), url = c.str("url"),
        localPath = c.str("local_path"), position = c.int("position"),
        clientUuid = c.str("client_uuid"), syncState = c.int("sync_state"),
    )

    private fun read(c: Cursor) = Venue(
        localId = c.long("local_id"),
        serverId = c.intOrNull("server_id"),
        clientUuid = c.str("client_uuid"),
        ownerId = c.int("owner_id"),
        ownerName = c.str("owner_name"),
        name = c.string("name"),
        sport = c.string("sport"),
        description = c.str("description"),
        address = c.string("address"),
        area = c.str("area"),
        city = c.str("city") ?: "Islamabad",
        latitude = c.doubleOrNull("latitude"),
        longitude = c.doubleOrNull("longitude"),
        pitchSize = c.str("pitch_size"),
        surface = c.str("surface"),
        courts = c.int("courts"),
        facilities = c.string("facilities").split(',').filter { it.isNotBlank() },
        priceStandard = c.int("price_standard"),
        pricePeak = c.intOrNull("price_peak"),
        peakStart = c.str("peak_start"),
        peakEnd = c.str("peak_end"),
        slotMinutes = c.int("slot_minutes"),
        coverUrl = c.str("cover_photo_url"),
        ratingAvg = c.double("rating_avg"),
        ratingCount = c.int("rating_count"),
        isActive = c.int("is_active") == 1,
        syncState = c.int("sync_state"),
    )

    /** Is the ground open at some point in this part of the day? (same as the server) */
    fun openDuring(hours: List<Hours>, band: String): Boolean {
        val want = when (band) {
            "morning" -> listOf(360 to 720)
            "afternoon" -> listOf(720 to 1020)
            "evening" -> listOf(1020 to 1260)
            else -> listOf(1260 to 1440, 0 to 180)
        }
        fun mins(t: String) = t.substring(0, 2).toInt() * 60 + t.substring(3, 5).toInt()
        return hours.any { h ->
            val o = mins(h.open)
            val c = mins(h.close)
            val open = when {
                c > o -> listOf(o to c)
                c == o -> listOf(0 to 1440)
                else -> listOf(o to 1440, 0 to c)
            }
            open.any { (a, b) -> want.any { (x, y) -> a < y && b > x } }
        }
    }
}
