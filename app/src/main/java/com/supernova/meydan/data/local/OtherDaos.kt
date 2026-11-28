package com.supernova.meydan.data.local

import android.database.Cursor
import com.supernova.meydan.data.Notice
import com.supernova.meydan.data.Review
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.local.MeydanDb.Companion.db
import java.util.UUID

/** Reviews: ones downloaded for Ground details, and ones written offline. */
object ReviewDao {

    fun forVenue(venueServerId: Int): List<Review> =
        db.list("SELECT * FROM reviews WHERE venue_id = ? ORDER BY created_at DESC", arrayOf(venueServerId.toString())) { read(it) }

    fun upsertFromServer(r: Review) {
        val values = cv(
            "server_id" to r.serverId, "client_uuid" to r.clientUuid, "booking_server_id" to r.bookingServerId,
            "venue_id" to r.venueId, "player_id" to r.playerId, "player_name" to r.playerName,
            "ground_rating" to r.groundRating, "owner_rating" to r.ownerRating,
            "tags" to r.tags.joinToString(","), "comment" to r.comment, "photos" to r.photos.joinToString(","),
            "created_at" to r.createdAt, "sync_state" to SyncState.SYNCED, "sync_error" to null,
        )
        val updated = db.update("reviews", values, "server_id = ? OR client_uuid = ?", arrayOf(r.serverId.toString(), r.clientUuid))
        if (updated == 0) db.insert("reviews", null, values)
    }

    /** A review written on the phone, with photo files to upload after it. */
    fun insertNew(r: Review, photoPaths: List<String>): Long {
        db.beginTransaction()
        try {
            val id = db.insert("reviews", null, cv(
                "client_uuid" to r.clientUuid, "booking_server_id" to r.bookingServerId,
                "booking_local_id" to r.bookingLocalId, "venue_id" to r.venueId,
                "player_id" to r.playerId, "player_name" to r.playerName,
                "ground_rating" to r.groundRating, "owner_rating" to r.ownerRating,
                "tags" to r.tags.joinToString(","), "comment" to r.comment,
                "created_at" to r.createdAt, "sync_state" to SyncState.NEW,
            ))
            photoPaths.forEach {
                db.insert("review_photos", null, cv("review_local_id" to id, "local_path" to it,
                    "client_uuid" to UUID.randomUUID().toString(), "sync_state" to SyncState.NEW))
            }
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun pendingUploads(): List<Review> =
        db.list("SELECT * FROM reviews WHERE sync_state = ${SyncState.NEW} ORDER BY local_id") { read(it) }

    /** Photo files (local id, review server id, path, uuid) waiting to upload. */
    fun pendingPhotos(): List<PendingReviewPhoto> =
        db.list(
            """SELECT p.local_id, p.local_path, p.client_uuid, r.server_id AS review_server_id
                 FROM review_photos p JOIN reviews r ON r.local_id = p.review_local_id
                WHERE p.sync_state = ${SyncState.NEW} AND r.server_id IS NOT NULL"""
        ) { PendingReviewPhoto(it.long("local_id"), it.int("review_server_id"), it.string("local_path"), it.string("client_uuid")) }

    fun markUploaded(localId: Long, server: Review) {
        db.update("reviews", cv("server_id" to server.serverId, "sync_state" to SyncState.SYNCED, "sync_error" to null),
            "local_id = ?", arrayOf(localId.toString()))
    }

    fun markFailed(localId: Long, error: String) {
        db.update("reviews", cv("sync_state" to SyncState.FAILED, "sync_error" to error), "local_id = ?", arrayOf(localId.toString()))
    }

    fun markPhotoDone(photoLocalId: Long, ok: Boolean) {
        db.update("review_photos", cv("sync_state" to if (ok) SyncState.SYNCED else SyncState.FAILED),
            "local_id = ?", arrayOf(photoLocalId.toString()))
    }

    /** A review written before its booking had a server id: fill it in now. */
    fun setBookingServerId(bookingLocalId: Long, bookingServerId: Int) {
        db.update("reviews", cv("booking_server_id" to bookingServerId),
            "booking_local_id = ? AND booking_server_id IS NULL", arrayOf(bookingLocalId.toString()))
    }

    private fun read(c: Cursor) = Review(
        localId = c.long("local_id"),
        serverId = c.intOrNull("server_id"),
        clientUuid = c.string("client_uuid"),
        bookingServerId = c.intOrNull("booking_server_id"),
        bookingLocalId = c.longOrNull("booking_local_id"),
        venueId = c.int("venue_id"),
        playerId = c.int("player_id"),
        playerName = c.string("player_name"),
        groundRating = c.int("ground_rating"),
        ownerRating = c.int("owner_rating"),
        tags = c.string("tags").split(',').filter { it.isNotBlank() },
        comment = c.str("comment"),
        photos = c.string("photos").split(',').filter { it.isNotBlank() },
        createdAt = c.string("created_at"),
        syncState = c.int("sync_state"),
    )
}

data class PendingReviewPhoto(val localId: Long, val reviewServerId: Int, val path: String, val clientUuid: String)

/** Saved grounds (the heart). Works offline; the change uploads later. */
object SavedDao {

    fun isSaved(venueServerId: Int): Boolean =
        db.count("SELECT COUNT(*) FROM saved_venues WHERE venue_id = ? AND saved = 1", arrayOf(venueServerId.toString())) > 0

    fun savedIds(): List<Int> =
        db.list("SELECT venue_id FROM saved_venues WHERE saved = 1") { it.int("venue_id") }

    /** Heart tapped: remember it now, upload on the next sync. */
    fun set(venueServerId: Int, saved: Boolean) {
        db.insertWithOnConflict("saved_venues", null,
            cv("venue_id" to venueServerId, "saved" to saved, "sync_state" to SyncState.NEW),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun pending(): List<Pair<Int, Boolean>> =
        db.list("SELECT venue_id, saved FROM saved_venues WHERE sync_state = ${SyncState.NEW}") {
            it.int("venue_id") to (it.int("saved") == 1)
        }

    fun markSynced(venueServerId: Int, saved: Boolean) {
        if (saved) db.update("saved_venues", cv("sync_state" to SyncState.SYNCED), "venue_id = ?", arrayOf(venueServerId.toString()))
        else db.delete("saved_venues", "venue_id = ?", arrayOf(venueServerId.toString()))
    }

    /** The server's full list replaces ours, except hearts still waiting to upload. */
    fun replaceFromServer(ids: List<Int>) {
        db.delete("saved_venues", "sync_state = ${SyncState.SYNCED}", null)
        ids.forEach {
            db.insertWithOnConflict("saved_venues", null, cv("venue_id" to it, "saved" to true, "sync_state" to SyncState.SYNCED),
                android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
        }
    }
}

/** Alerts (screen 15). Every push is also downloaded here by the sync. */
object NoticeDao {

    fun all(): List<Notice> =
        db.list("SELECT * FROM notifications ORDER BY created_at DESC, id DESC LIMIT 100") {
            Notice(it.int("id"), it.string("type"), it.string("title"), it.string("body"),
                it.intOrNull("ref_id"), it.int("is_read") == 1, it.string("created_at"))
        }

    fun unreadCount(): Int = db.count("SELECT COUNT(*) FROM notifications WHERE is_read = 0")

    fun upsert(n: Notice) {
        db.insertWithOnConflict("notifications", null, cv(
            "id" to n.id, "type" to n.type, "title" to n.title, "body" to n.body,
            "ref_id" to n.refId, "is_read" to n.isRead, "created_at" to n.createdAt,
        ), android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun markRead(id: Int) {
        db.update("notifications", cv("is_read" to true), "id = ?", arrayOf(id.toString()))
    }

    fun markAllRead() {
        db.update("notifications", cv("is_read" to true), null, null)
    }
}
