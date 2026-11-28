package com.supernova.meydan.sync

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Notice
import com.supernova.meydan.data.Review
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.User
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.NoticeDao
import com.supernova.meydan.data.local.ReviewDao
import com.supernova.meydan.data.local.SavedDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.ApiException
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.push.Notifier
import com.supernova.meydan.util.Images
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Offline-first sync (API.md section 4):
 *  1. PUSH everything created on the phone while offline, oldest first:
 *     grounds → ground photos → booking requests → reviews → review photos → saved hearts.
 *  2. PULL everything that changed on the server since the last sync and
 *     write it into SQLite (sync/pull.php?since=...).
 *
 * Runs in the background from SyncWorker (WorkManager waits for internet)
 * and right away from runNow() when the app sees the network come back.
 */
object SyncEngine {

    private const val TAG = "MeydanSync"
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()

    /** Screens register to reload their lists after a sync finishes. */
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    /** Sync now on a background thread; [done] gets true if everything went through. */
    fun runNow(context: Context, done: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        executor.execute {
            val ok = run(app)
            main.post { done?.invoke(ok) }
        }
    }

    /**
     * One full sync. Returns false if the server couldn't be reached
     * (the worker then retries later). Never throws.
     */
    fun run(context: Context): Boolean = synchronized(lock) {
        if (!Session.isLoggedIn) return true
        try {
            pushAll(context)
            pull()
            Session.lastSyncMillis = System.currentTimeMillis()
            main.post { listeners.toList().forEach { it() } }
            true
        } catch (e: ApiException) {
            Log.w(TAG, "sync stopped: ${e.code} ${e.message}")
            if (e.status == 401) main.post { listeners.toList().forEach { it() } }
            false
        } catch (e: Exception) {
            Log.e(TAG, "sync crashed", e)
            false
        }
    }

    // ------------------------------------------------------------------ push

    private fun pushAll(context: Context) {
        pushVenues()
        pushVenuePhotos()
        pushBookings(context)
        pushReviews()
        pushReviewPhotos()
        pushSaved()
    }

    /** Grounds an owner published offline. */
    private fun pushVenues() {
        for (v in VenueDao.pendingUploads()) {
            try {
                val hours = JSONArray()
                v.hours.forEach { hours.put(JSONObject().put("day_of_week", it.day).put("open_time", it.open).put("close_time", it.close)) }
                val resp = Api.postSync("venues/create.php", mapOf(
                    "client_uuid" to v.clientUuid, "name" to v.name, "sport" to v.sport,
                    "description" to v.description, "address" to v.address, "area" to v.area, "city" to v.city,
                    "pitch_size" to v.pitchSize, "surface" to v.surface, "courts" to v.courts,
                    "facilities" to JSONArray(v.facilities).toString(),
                    "price_standard" to v.priceStandard, "price_peak" to v.pricePeak,
                    "peak_start" to v.peakStart, "peak_end" to v.peakEnd, "slot_minutes" to v.slotMinutes,
                    "hours" to hours.toString(), "blocked_dates" to JSONArray(v.blockedDates).toString(),
                ))
                VenueDao.markUploaded(v.localId, Venue.from(resp.data.getJSONObject("venue")))
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
                VenueDao.markFailed(v.localId, e.message ?: e.code)
            }
        }
    }

    private fun pushVenuePhotos() {
        for ((venueServerId, photo) in VenueDao.pendingPhotos()) {
            val b64 = photo.localPath?.let { Images.base64(it) }
            if (b64 == null) { VenueDao.markPhotoFailed(photo.localId); continue }
            try {
                val resp = Api.postSync("venues/upload_photo.php", mapOf(
                    "venue_id" to venueServerId, "client_uuid" to photo.clientUuid,
                    "position" to photo.position, "image" to b64,
                ))
                val p = resp.data.getJSONObject("photo")
                VenueDao.markPhotoUploaded(photo.localId, p.getInt("id"), p.getString("url"))
                VenueDao.upsertFromServer(Venue.from(resp.data.getJSONObject("venue")))
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
                VenueDao.markPhotoFailed(photo.localId)
            }
        }
    }

    /** Booking requests sent while offline. A refused one (slot taken) gets a local notification. */
    private fun pushBookings(context: Context) {
        for (b in BookingDao.pendingUploads()) {
            try {
                val resp = Api.postSync("bookings/create.php", mapOf(
                    "client_uuid" to b.clientUuid, "venue_id" to b.venueId, "court_no" to b.courtNo,
                    "start_at" to b.startAt, "end_at" to b.endAt, "players" to b.players, "note" to b.note,
                ))
                val saved = Booking.from(resp.data.getJSONObject("booking"))
                BookingDao.upsertFromServer(saved)
                ReviewDao.setBookingServerId(b.localId, saved.serverId!!)
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
                BookingDao.markFailed(b.localId, e.message ?: e.code)
                Notifier.showLocal(context, "Request not sent",
                    "${b.venueName}: ${e.message}", localBookingId = b.localId)
            }
        }
    }

    private fun pushReviews() {
        for (r in ReviewDao.pendingUploads()) {
            val bookingId = r.bookingServerId ?: continue   // its booking hasn't uploaded yet
            try {
                val resp = Api.postSync("reviews/create.php", mapOf(
                    "client_uuid" to r.clientUuid, "booking_id" to bookingId,
                    "ground_rating" to r.groundRating, "owner_rating" to r.ownerRating,
                    "tags" to JSONArray(r.tags).toString(), "comment" to r.comment,
                ))
                ReviewDao.markUploaded(r.localId, Review.from(resp.data.getJSONObject("review")))
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
                ReviewDao.markFailed(r.localId, e.message ?: e.code)
            }
        }
    }

    private fun pushReviewPhotos() {
        for (p in ReviewDao.pendingPhotos()) {
            val b64 = Images.base64(p.path)
            if (b64 == null) { ReviewDao.markPhotoDone(p.localId, false); continue }
            try {
                Api.postSync("reviews/upload_photo.php", mapOf(
                    "review_id" to p.reviewServerId, "client_uuid" to p.clientUuid, "image" to b64,
                ))
                ReviewDao.markPhotoDone(p.localId, true)
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
                ReviewDao.markPhotoDone(p.localId, false)
            }
        }
    }

    private fun pushSaved() {
        for ((venueId, saved) in SavedDao.pending()) {
            try {
                Api.postSync("saved/set.php", mapOf("venue_id" to venueId, "saved" to if (saved) 1 else 0))
            } catch (e: ApiException) {
                if (!e.isRejected) throw e
            }
            SavedDao.markSynced(venueId, saved)
        }
    }

    // ------------------------------------------------------------------ pull

    private fun pull() {
        val resp = Api.getSync("sync/pull.php", mapOf("since" to Session.lastSyncAt))
        ingest(resp.data)
        Session.lastSyncAt = resp.getString("server_time")
    }

    /** Write a sync/pull.php response into SQLite. Also used right after login. */
    fun ingest(d: JSONObject) {
        d.optJSONObject("user")?.let { Session.user = User.from(it) }
        d.optJSONObject("stats")?.let { Session.stats = it }
        d.optJSONArray("venues").objects().forEach { VenueDao.upsertFromServer(Venue.from(it)) }
        d.optJSONArray("my_bookings").objects().forEach { BookingDao.upsertFromServer(Booking.from(it)) }
        d.optJSONArray("owner_bookings").objects().forEach { BookingDao.upsertFromServer(Booking.from(it)) }
        d.optJSONArray("saved_venue_ids")?.let { arr -> SavedDao.replaceFromServer((0 until arr.length()).map { arr.getInt(it) }) }
        d.optJSONArray("notifications").objects().forEach { NoticeDao.upsert(Notice.from(it)) }
    }

    /** Full download right after login / sign up, before opening Home. */
    fun firstPull(done: (Boolean) -> Unit) {
        Api.get("sync/pull.php", emptyMap(), { resp ->
            executor.execute {
                val ok = try {
                    synchronized(lock) {
                        ingest(resp.data)
                        Session.lastSyncAt = resp.getString("server_time")
                        Session.lastSyncMillis = System.currentTimeMillis()
                    }
                    true
                } catch (e: Exception) {
                    Log.e(TAG, "first pull failed", e)
                    false
                }
                main.post { done(ok) }
            }
        }, { done(false) })
    }
}
