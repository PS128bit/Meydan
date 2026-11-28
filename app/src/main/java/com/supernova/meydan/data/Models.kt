package com.supernova.meydan.data

import org.json.JSONArray
import org.json.JSONObject

/*
 * The app's data, matching the JSON objects in backend/API.md.
 * Each class can be built from the server's JSON (from) and is stored in
 * SQLite by the DAOs in data/local.
 */

/** Sync states for rows the phone created or changed (see API.md section 4). */
object SyncState {
    const val SYNCED = 0
    const val NEW = 1       // created on the phone, waiting to upload
    const val EDITED = 2    // changed on the phone, waiting to upload
    const val FAILED = 3    // the server refused it (e.g. slot taken); see syncError
}

// ---- small JSON helpers ----------------------------------------------------

/** String or null (optString returns "null"/"" for missing values). */
fun JSONObject.str(name: String): String? =
    if (!has(name) || isNull(name)) null else getString(name)

fun JSONObject.intOrNull(name: String): Int? =
    if (!has(name) || isNull(name)) null else getInt(name)

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { getString(it) }

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

// ---- users -----------------------------------------------------------------

data class User(
    val id: Int,
    val name: String,
    val phone: String,
    val email: String?,
    val role: String,
    val avatarUrl: String?,
    val createdAt: String?,
) {
    val isOwner: Boolean get() = role == "owner"
    val firstName: String get() = name.substringBefore(' ')

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("phone", phone)
        .put("email", email ?: JSONObject.NULL).put("role", role)
        .put("avatar_url", avatarUrl ?: JSONObject.NULL)
        .put("created_at", createdAt ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject) = User(
            id = j.getInt("id"),
            name = j.getString("name"),
            phone = j.getString("phone"),
            email = j.str("email"),
            role = j.getString("role"),
            avatarUrl = j.str("avatar_url"),
            createdAt = j.str("created_at"),
        )
    }
}

// ---- grounds ---------------------------------------------------------------

data class Photo(
    val localId: Long = 0,
    val serverId: Int? = null,
    val url: String? = null,        // server path, null until uploaded
    val localPath: String? = null,  // file on this phone (picked offline)
    val position: Int = 0,
    val clientUuid: String? = null,
    val syncState: Int = SyncState.SYNCED,
) {
    /** What to give Glide: the server image, or the local file before it uploads. */
    val source: String? get() = url ?: localPath
}

data class Hours(val day: Int, val open: String, val close: String)

data class Venue(
    val localId: Long = 0,
    val serverId: Int? = null,
    val clientUuid: String? = null,
    val ownerId: Int,
    val ownerName: String? = null,
    val name: String,
    val sport: String,
    val description: String? = null,
    val address: String,
    val area: String? = null,
    val city: String = "Islamabad",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val pitchSize: String? = null,
    val surface: String? = null,
    val courts: Int = 1,
    val facilities: List<String> = emptyList(),
    val priceStandard: Int,
    val pricePeak: Int? = null,
    val peakStart: String? = null,
    val peakEnd: String? = null,
    val slotMinutes: Int = 60,
    val coverUrl: String? = null,
    val ratingAvg: Double = 0.0,
    val ratingCount: Int = 0,
    val isActive: Boolean = true,
    val photos: List<Photo> = emptyList(),
    val hours: List<Hours> = emptyList(),
    val blockedDates: List<String> = emptyList(),
    val syncState: Int = SyncState.SYNCED,
) {
    /** Cover for lists: server cover, else the first photo (maybe still local). */
    val coverSource: String? get() = coverUrl ?: photos.minByOrNull { it.position }?.source

    companion object {
        fun from(j: JSONObject) = Venue(
            serverId = j.getInt("id"),
            clientUuid = j.str("client_uuid"),
            ownerId = j.getInt("owner_id"),
            name = j.getString("name"),
            sport = j.getString("sport"),
            description = j.str("description"),
            address = j.getString("address"),
            area = j.str("area"),
            city = j.str("city") ?: "Islamabad",
            latitude = if (j.isNull("latitude")) null else j.getDouble("latitude"),
            longitude = if (j.isNull("longitude")) null else j.getDouble("longitude"),
            pitchSize = j.str("pitch_size"),
            surface = j.str("surface"),
            courts = j.optInt("courts", 1),
            facilities = j.optJSONArray("facilities").strings(),
            priceStandard = j.getInt("price_standard"),
            pricePeak = j.intOrNull("price_peak"),
            peakStart = j.str("peak_start"),
            peakEnd = j.str("peak_end"),
            slotMinutes = j.optInt("slot_minutes", 60),
            coverUrl = j.str("cover_photo_url"),
            ratingAvg = j.optDouble("rating_avg", 0.0),
            ratingCount = j.optInt("rating_count", 0),
            isActive = j.optBoolean("is_active", true),
            photos = j.optJSONArray("photos").objects().map {
                Photo(serverId = it.getInt("id"), url = it.getString("url"),
                    position = it.optInt("position"), clientUuid = it.str("client_uuid"))
            },
            hours = j.optJSONArray("hours").objects().map {
                Hours(it.getInt("day_of_week"), it.getString("open_time"), it.getString("close_time"))
            },
            blockedDates = j.optJSONArray("blocked_dates").strings(),
        )
    }
}

// ---- bookings --------------------------------------------------------------

data class Booking(
    val localId: Long = 0,
    val serverId: Int? = null,
    val clientUuid: String,
    val venueId: Int,
    val venueName: String,
    val venueSport: String,
    val venueAddress: String,
    val venueCover: String? = null,
    val playerId: Int,
    val playerName: String,
    val playerPhone: String? = null,
    val ownerId: Int,
    val ownerName: String,
    val ownerPhone: String? = null,
    val courtNo: Int,
    val startAt: String,
    val endAt: String,
    val players: Int,
    val note: String? = null,
    val totalPrice: Int,
    val status: String,             // pending | accepted | declined | cancelled
    val declineReason: String? = null,
    val respondedAt: String? = null,
    val cancelledAt: String? = null,
    val reviewId: Int? = null,
    val createdAt: String,
    val syncState: Int = SyncState.SYNCED,
    val syncError: String? = null,
) {
    companion object {
        fun from(j: JSONObject) = Booking(
            serverId = j.getInt("id"),
            clientUuid = j.getString("client_uuid"),
            venueId = j.getInt("venue_id"),
            venueName = j.getString("venue_name"),
            venueSport = j.getString("venue_sport"),
            venueAddress = j.getString("venue_address"),
            venueCover = j.str("venue_cover_photo_url"),
            playerId = j.getInt("player_id"),
            playerName = j.getString("player_name"),
            playerPhone = j.str("player_phone"),
            ownerId = j.getInt("owner_id"),
            ownerName = j.getString("owner_name"),
            ownerPhone = j.str("owner_phone"),
            courtNo = j.getInt("court_no"),
            startAt = j.getString("start_at"),
            endAt = j.getString("end_at"),
            players = j.getInt("players"),
            note = j.str("note"),
            totalPrice = j.getInt("total_price"),
            status = j.getString("status"),
            declineReason = j.str("decline_reason"),
            respondedAt = j.str("responded_at"),
            cancelledAt = j.str("cancelled_at"),
            reviewId = j.intOrNull("review_id"),
            createdAt = j.getString("created_at"),
        )
    }
}

// ---- reviews ---------------------------------------------------------------

data class Review(
    val localId: Long = 0,
    val serverId: Int? = null,
    val clientUuid: String,
    val bookingServerId: Int? = null,
    val bookingLocalId: Long? = null,
    val venueId: Int,
    val playerId: Int,
    val playerName: String,
    val groundRating: Int,
    val ownerRating: Int,
    val tags: List<String> = emptyList(),
    val comment: String? = null,
    val photos: List<String> = emptyList(),
    val createdAt: String,
    val syncState: Int = SyncState.SYNCED,
) {
    companion object {
        fun from(j: JSONObject) = Review(
            serverId = j.getInt("id"),
            clientUuid = j.getString("client_uuid"),
            bookingServerId = j.getInt("booking_id"),
            venueId = j.getInt("venue_id"),
            playerId = j.getInt("player_id"),
            playerName = j.getString("player_name"),
            groundRating = j.getInt("ground_rating"),
            ownerRating = j.getInt("owner_rating"),
            tags = j.optJSONArray("tags").strings(),
            comment = j.str("comment"),
            photos = j.optJSONArray("photos").strings(),
            createdAt = j.getString("created_at"),
        )
    }
}

// ---- alerts ----------------------------------------------------------------

data class Notice(
    val id: Int,
    val type: String,
    val title: String,
    val body: String,
    val refId: Int?,
    var isRead: Boolean,
    val createdAt: String,
) {
    companion object {
        fun from(j: JSONObject) = Notice(
            id = j.getInt("id"),
            type = j.getString("type"),
            title = j.getString("title"),
            body = j.getString("body"),
            refId = j.intOrNull("ref_id"),
            isRead = j.optBoolean("is_read"),
            createdAt = j.getString("created_at"),
        )
    }
}
