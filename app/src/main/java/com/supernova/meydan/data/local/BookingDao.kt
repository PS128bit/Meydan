package com.supernova.meydan.data.local

import android.database.Cursor
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.local.MeydanDb.Companion.db

/**
 * Bookings in the local database: the player's own requests and, for owners,
 * requests for their grounds. Requests sent offline wait here with
 * sync_state = NEW until the sync uploads them.
 */
object BookingDao {

    /** review_id value meaning "a review was written offline and is waiting to upload". */
    const val REVIEW_PENDING = -1

    fun get(localId: Long): Booking? =
        db.first("SELECT * FROM bookings WHERE local_id = ?", arrayOf(localId.toString())) { read(it) }

    fun getByServerId(serverId: Int): Booking? =
        db.first("SELECT * FROM bookings WHERE server_id = ?", arrayOf(serverId.toString())) { read(it) }

    /** Everything this player booked, newest match first. */
    fun forPlayer(playerId: Int): List<Booking> =
        db.list("SELECT * FROM bookings WHERE player_id = ? ORDER BY start_at DESC", arrayOf(playerId.toString())) { read(it) }

    /** Requests for this owner's grounds, soonest first. */
    fun forOwner(ownerId: Int): List<Booking> =
        db.list("SELECT * FROM bookings WHERE owner_id = ? AND player_id <> ? ORDER BY start_at ASC",
            arrayOf(ownerId.toString(), ownerId.toString())) { read(it) }

    /** Bookings on one ground that overlap [from, to) — for the owner's schedule. */
    fun forVenueBetween(venueServerId: Int, from: String, to: String): List<Booking> =
        db.list(
            """SELECT * FROM bookings WHERE venue_id = ? AND status IN ('pending', 'accepted')
                AND start_at < ? AND end_at > ? ORDER BY court_no, start_at""",
            arrayOf(venueServerId.toString(), to, from)
        ) { read(it) }

    fun pendingUploads(): List<Booking> =
        db.list("SELECT * FROM bookings WHERE sync_state = ${SyncState.NEW} ORDER BY local_id") { read(it) }

    fun countPendingUploads(): Int =
        db.count("SELECT COUNT(*) FROM bookings WHERE sync_state = ${SyncState.NEW}")

    /** Save a booking that came from the server (matched by id or by the phone's uuid). */
    fun upsertFromServer(b: Booking) {
        val existing = db.first(
            "SELECT local_id, review_id FROM bookings WHERE server_id = ? OR client_uuid = ?",
            arrayOf(b.serverId.toString(), b.clientUuid)
        ) { it.long("local_id") to it.intOrNull("review_id") }
        // Keep the "review waiting to upload" marker until the server has the review.
        val reviewId = b.reviewId ?: existing?.second?.takeIf { it == REVIEW_PENDING }
        val values = values(b.copy(reviewId = reviewId, syncState = SyncState.SYNCED, syncError = null))
        if (existing == null) db.insert("bookings", null, values)
        else db.update("bookings", values, "local_id = ?", arrayOf(existing.first.toString()))
    }

    /** A request made on the phone. Returns its local id. */
    fun insertNew(b: Booking): Long = db.insert("bookings", null, values(b.copy(syncState = SyncState.NEW)))

    fun markFailed(localId: Long, error: String) {
        db.update("bookings", cv("sync_state" to SyncState.FAILED, "sync_error" to error),
            "local_id = ?", arrayOf(localId.toString()))
    }

    fun markReviewPending(localId: Long) {
        db.update("bookings", cv("review_id" to REVIEW_PENDING), "local_id = ?", arrayOf(localId.toString()))
    }

    fun delete(localId: Long) {
        db.delete("bookings", "local_id = ?", arrayOf(localId.toString()))
    }

    private fun values(b: Booking) = cv(
        "server_id" to b.serverId, "client_uuid" to b.clientUuid,
        "venue_id" to b.venueId, "venue_name" to b.venueName, "venue_sport" to b.venueSport,
        "venue_address" to b.venueAddress, "venue_cover_photo_url" to b.venueCover,
        "player_id" to b.playerId, "player_name" to b.playerName, "player_phone" to b.playerPhone,
        "owner_id" to b.ownerId, "owner_name" to b.ownerName, "owner_phone" to b.ownerPhone,
        "court_no" to b.courtNo, "start_at" to b.startAt, "end_at" to b.endAt,
        "players" to b.players, "note" to b.note, "total_price" to b.totalPrice,
        "status" to b.status, "decline_reason" to b.declineReason,
        "responded_at" to b.respondedAt, "cancelled_at" to b.cancelledAt,
        "review_id" to b.reviewId, "created_at" to b.createdAt,
        "sync_state" to b.syncState, "sync_error" to b.syncError,
    )

    private fun read(c: Cursor) = Booking(
        localId = c.long("local_id"),
        serverId = c.intOrNull("server_id"),
        clientUuid = c.string("client_uuid"),
        venueId = c.int("venue_id"),
        venueName = c.string("venue_name"),
        venueSport = c.string("venue_sport"),
        venueAddress = c.string("venue_address"),
        venueCover = c.str("venue_cover_photo_url"),
        playerId = c.int("player_id"),
        playerName = c.string("player_name"),
        playerPhone = c.str("player_phone"),
        ownerId = c.int("owner_id"),
        ownerName = c.string("owner_name"),
        ownerPhone = c.str("owner_phone"),
        courtNo = c.int("court_no"),
        startAt = c.string("start_at"),
        endAt = c.string("end_at"),
        players = c.int("players"),
        note = c.str("note"),
        totalPrice = c.int("total_price"),
        status = c.string("status"),
        declineReason = c.str("decline_reason"),
        respondedAt = c.str("responded_at"),
        cancelledAt = c.str("cancelled_at"),
        reviewId = c.intOrNull("review_id"),
        createdAt = c.string("created_at"),
        syncState = c.int("sync_state"),
        syncError = c.str("sync_error"),
    )
}
