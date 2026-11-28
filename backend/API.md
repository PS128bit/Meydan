# Meydan API contract

The agreement between the PHP backend (Hadi) and the Android app (Anas). If something here changes, change it here first and tell the other person.

**Status:** every endpoint below is built and tested (✅). Push notifications start working once the Firebase key file is in place (see the end of section 3).

---

## 1. Conventions

### Base URL
| Running on | BASE_URL |
|---|---|
| Android emulator | `http://10.0.2.2/meydan_api/` |
| Real phone (same Wi-Fi / hotspot as laptop) | `http://<laptop IPv4 from ipconfig>/meydan_api/` |

Check it in a browser first: `BASE_URL + ping.php` should show `"status":"ok"`.

### Sending requests
- `GET` for reading, `POST` for anything that changes data.
- POST bodies can be **form fields** (Volley `StringRequest` + `getParams()`) or a **JSON body** (`JsonObjectRequest`). The server accepts both.
- Lists inside form fields (hours, facilities, tags) are sent as a **JSON string**, e.g. `facilities=["parking","floodlights"]`. `parking,floodlights` also works.
- **Auth:** every endpoint except `ping`, `register` and `login` needs the header
  `X-Auth-Token: <token>`. Volley: override `getHeaders()`.

### Formats
| Kind | Format | Example |
|---|---|---|
| Datetime | `YYYY-MM-DD HH:MM:SS`, Asia/Karachi local time | `2026-11-29 20:00:00` |
| Date | `YYYY-MM-DD` | `2026-11-29` |
| Time | `HH:MM` (24 h) | `18:00` |
| Day of week | 1 = Monday … 7 = Sunday (same as Kotlin `DayOfWeek.value`) | `5` |
| Money | whole rupees, integer | `3800` |
| Image paths | relative to BASE_URL. Full URL = `BASE_URL + url` | `uploads/venues/3f2a….jpg` |
| Phone | stored as `03XXXXXXXXX`. Server accepts `0300 1234567`, `300-1234567`, `+92 300 1234567` | `03003333333` |

### Responses
Every response has the same envelope:

```json
{ "success": true,  "data": { … }, "server_time": "2026-11-28 20:15:03" }
{ "success": false, "message": "Slot already taken", "error": "SLOT_TAKEN", "server_time": "…" }
```

- Show `message` to the user. Make app decisions using `error`.
- `server_time` is in **every** response. Sync uses it as the next `since`, so the phone's own clock never matters.
- Volley: a non-2xx status goes to the **error listener**. Read the body from `error.networkResponse.data` to get `message` and `error`.

### Error codes
| HTTP | `error` | When |
|---|---|---|
| 400 | `VALIDATION` | Missing or invalid field. `fields` lists which ones |
| 400 | `BAD_IMAGE` | Not Base64, too big (>5 MB) or not JPEG/PNG/WebP |
| 401 | `UNAUTHORIZED` | No token or bad token → send the user to Login |
| 401 | `BAD_LOGIN` | Wrong phone/email or password |
| 403 | `NOT_OWNER` | Owner-only endpoint called in player mode |
| 403 | `FORBIDDEN` | Not your booking / ground |
| 403 | `TOO_LATE_TO_CANCEL` | Less than 6 hours before the match |
| 404 | `NOT_FOUND` | No such id |
| 405 | `METHOD_NOT_ALLOWED` | GET on a POST endpoint, or the other way round |
| 409 | `PHONE_TAKEN` / `EMAIL_TAKEN` | Sign up / profile edit |
| 409 | `SLOT_TAKEN` | Clashes with an accepted booking |
| 409 | `ALREADY_REVIEWED` | That booking already has a review |
| 409 | `ALREADY_ANSWERED` | Accept/decline/cancel on a booking that isn't pending (or accepted, for cancel) any more |
| 409 | `DUPLICATE` | A `client_uuid` that another user already used |
| 422 | `SLOT_INVALID` | Outside opening hours, blocked date, in the past, wrong length, court doesn't exist |
| 500 | `SERVER` | PHP error. `detail` explains it while `debug` is on in config.php |

### Offline-created rows: `client_uuid`
Anything the phone can create offline (booking, review, ground, photos) sends a `client_uuid`. The phone makes it with `UUID.randomUUID().toString()` when the row is first saved in SQLite. If the same `client_uuid` arrives twice (a retried upload), the server **returns the existing row with 200** instead of making a duplicate. The phone then stores the returned `id` as `server_id`.

---

## 2. Objects

These shapes are produced by `format.php`. Use those functions in every endpoint so the shapes stay identical.

### User — `user_out()`
```json
{ "id": 3, "name": "Hamza Khan", "phone": "03003333333", "email": "hamza@meydan.pk",
  "role": "player", "avatar_url": null, "created_at": "…", "updated_at": "…" }
```
`role` is `player` or `owner`. Never includes the password hash, token or FCM token.

### Stats — `user_stats()` (Profile)
```json
{ "games_played": 2, "grounds_played": 2, "reviews_posted": 1 }
```

### Venue — `venues_out()` / `venue_out()`
```json
{
  "id": 1, "client_uuid": null, "owner_id": 1,
  "name": "Kickoff Futsal Arena", "sport": "futsal",
  "description": "Indoor 5-a-side court…", "address": "F-11 Markaz, Islamabad",
  "area": "F-11", "city": "Islamabad", "latitude": 33.6844, "longitude": 72.9889,
  "pitch_size": "5-a-side", "surface": "Artificial turf", "courts": 3,
  "facilities": ["parking", "floodlights", "changing_rooms", "water", "indoor"],
  "price_standard": 3000, "price_peak": 3800, "peak_start": "18:00", "peak_end": "23:00",
  "slot_minutes": 60, "cover_photo_url": "uploads/venues/….jpg",
  "rating_avg": 4.5, "rating_count": 2, "is_active": true,
  "created_at": "…", "updated_at": "…",
  "photos": [ { "id": 4, "client_uuid": "…", "url": "uploads/venues/….jpg", "position": 0 } ],
  "hours": [ { "day_of_week": 1, "open_time": "16:00", "close_time": "03:00" } ],
  "blocked_dates": ["2026-12-08"]
}
```
- `sport`: `futsal` `cricket` `padel` `squash` `table_tennis` `swimming` `event_hall` `workshop`
- `facilities`: `parking` `floodlights` `changing_rooms` `water` `indoor` `washrooms` `cafe`
- `hours`: a day that isn't listed is closed. `close_time` earlier than `open_time` means it closes after midnight. `open_time` equal to `close_time` means open 24 hours.
- `price_peak`/`peak_start`/`peak_end` are `null` when there's no peak price.
- `distance_km` (in `venues/list.php` only) is filled in when the request sent `lat` and `lng`, otherwise `null`.
- The same object everywhere (list, detail, sync), so the phone needs one parser.

### Booking — `booking_out()` (use `BOOKING_SELECT` for the query)
```json
{
  "id": 1, "client_uuid": "…", "venue_id": 1,
  "venue_name": "Kickoff Futsal Arena", "venue_sport": "futsal",
  "venue_address": "F-11 Markaz, Islamabad", "venue_cover_photo_url": null,
  "player_id": 3, "player_name": "Hamza Khan", "player_phone": null, "player_avatar_url": null,
  "owner_id": 1, "owner_name": "Bilal Ahmed", "owner_phone": "03001111111",
  "court_no": 1, "start_at": "2026-11-29 20:00:00", "end_at": "2026-11-29 22:00:00",
  "players": 10, "note": "We'll bring our own ball…", "total_price": 7600,
  "status": "accepted", "decline_reason": null,
  "responded_at": "…", "cancelled_at": null, "is_past": false, "review_id": null,
  "created_at": "…", "updated_at": "…"
}
```
- `status`: `pending` → `accepted` | `declined`, and `pending`/`accepted` → `cancelled` (by the player).
- `owner_phone` is only filled in once the booking is accepted ("shared once your booking is confirmed"). The owner always sees `player_phone`.
- **Tabs on "Your matches":** Upcoming = `accepted` and not `is_past`. Pending = `pending`. Past = `is_past`, or `declined`/`cancelled`.
- "Rate your game" shows when `status = accepted`, `is_past = true` and `review_id = null`.
- Booking timeline (screens 10, 12): request sent = `created_at`, owner replied = `responded_at`, match = `start_at`, rated = `review_id` set.

### Review — `reviews_out()`
```json
{ "id": 1, "client_uuid": "…", "booking_id": 3, "venue_id": 1, "player_id": 3,
  "player_name": "Hamza Khan", "player_avatar_url": null,
  "ground_rating": 5, "owner_rating": 4,
  "tags": ["good_turf", "bright_lights", "quick_replies"],
  "comment": "Turf was in great shape…", "photos": ["uploads/reviews/….jpg"],
  "created_at": "…" }
```
`tags`: `good_turf` `bright_lights` `clean` `easy_parking` `overpriced` `quick_replies` `friendly` `on_time`

### Notification — `notification_out()`
```json
{ "id": 7, "type": "booking_accepted", "title": "Booking accepted",
  "body": "Kickoff Futsal Arena accepted your request for tomorrow, 8–10 PM.",
  "ref_id": 1, "is_read": false, "created_at": "…", "updated_at": "…" }
```
`type`: `booking_request` `booking_accepted` `booking_declined` `booking_cancelled` `new_review` `system`. `ref_id` is the booking id (or review id for `new_review`). Tapping an alert opens that booking.

---

## 3. Endpoints

### Health
| | |
|---|---|
| ✅ `GET ping.php` | No auth. → `{ status: "ok", database: "connected", version: 1 }` |

### Auth and profile (screens 02, 03, 16)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `POST auth/register.php` | `name`, `phone`, `password` (≥ 8), `email`?, `role`? (`player`/`owner`) | **201** `{ user, token }` · 409 `PHONE_TAKEN` / `EMAIL_TAKEN` |
| ✅ `POST auth/login.php` | `identifier` (phone **or** email), `password` | `{ user, token, stats }` · 401 `BAD_LOGIN` |
| ✅ `GET auth/me.php` | — | `{ user, stats }`. Call on app start to check the saved token |
| ✅ `POST auth/update_profile.php` | any of: `name`, `email` (send `""` to remove it), `phone`, `role` (`player`/`owner`, for "Own a ground?"), `avatar` (Base64) | `{ user }` · 409 `PHONE_TAKEN` / `EMAIL_TAKEN` |
| ✅ `POST auth/change_password.php` | `current_password`, `new_password` | `{ }` · 401 `BAD_LOGIN` if current is wrong |
| ✅ `POST auth/save_fcm_token.php` | `fcm_token` | `{ }`. Called after login and from `onNewToken` |
| ✅ `POST auth/logout.php` | — | `{ }`. Sets `fcm_token = NULL` so this phone stops getting pushes |

### Grounds: player side (04–08, 14)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `GET venues/list.php` | All optional: `q` (matches name, area, address, sport), `sport`, `city`, `min_price`, `max_price` (on `price_standard`), `facilities` (all must match), `time_band` (`morning` 06–12, `afternoon` 12–17, `evening` 17–21, `night` 21–03: open at some point in that band on any day), `lat` + `lng` + `max_km`, `sort` (`rating` default, `price_asc`, `price_desc`, `newest`, `distance`), `page` (1), `per_page` (50) | `{ venues: [Venue], total, page, per_page }`. Only `is_active = 1` |
| ✅ `GET venues/detail.php` | `id` | `{ venue: Venue, owner: { id, name, avatar_url }, reviews: [Review] (newest 10), is_saved }` |
| ✅ `GET venues/slots.php` | `venue_id`, `date` | `{ date, is_open, is_blocked, open_time, close_time, opens_at, closes_at, slot_minutes, courts, price_standard, price_peak, peak_start, peak_end, taken: [{ court_no, start_at, end_at, status, is_mine }] }`. `opens_at`/`closes_at` are full datetimes (closing can be the next day). `taken` = accepted bookings plus **my own** pending ones. The app builds the grid (Open / Picked / Taken) from this |
| ✅ `POST saved/set.php` | `venue_id`, `saved` (`1`/`0`) | `{ venue_id, saved }`. Idempotent: setting the same value twice is fine. Better than a toggle for offline sync |
| ✅ `GET saved/list.php` | — | `{ venues: [Venue] }` |

Distance (only when `lat`/`lng` are sent): add this column to the SELECT and `venue_fields()` passes it through:
```sql
6371 * ACOS(LEAST(1, COS(RADIANS(?)) * COS(RADIANS(latitude)) * COS(RADIANS(longitude) - RADIANS(?))
                    + SIN(RADIANS(?)) * SIN(RADIANS(latitude)))) AS distance_km   -- params: lat, lng, lat
```

### Bookings: player side (09–12)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `POST bookings/create.php` | `client_uuid`, `venue_id`, `court_no`, `start_at`, `end_at`, `players`, `note`? | **201** `{ booking }` (or 200 if the `client_uuid` already exists). See rules below |
| ✅ `GET bookings/mine.php` | `tab`? (`upcoming`/`pending`/`past`/`all`, default `all`) | `{ bookings: [Booking] }`. Upcoming sorted soonest first, past latest first |
| ✅ `GET bookings/detail.php` | `id` | `{ booking }`. Allowed for the player or the ground's owner, otherwise 403 |
| ✅ `POST bookings/cancel.php` | `id` | `{ booking }`. Player only. A **pending** request can be withdrawn any time before it starts; an **accepted** booking only up to 6 hours before `start_at`, else 403 `TOO_LATE_TO_CANCEL`. Notifies the owner (`booking_cancelled`) |

**`bookings/create.php` rules** (the server checks all of these, never the app alone):
1. `start_at` is in the future. `end_at > start_at`, and the length is a multiple of `slot_minutes`.
2. `1 ≤ court_no ≤ venue.courts`. Not the player's own ground.
3. The date isn't in `venue_blocked_dates`. The whole slot is inside `venue_hours` for that weekday. For late-night hours, a slot after midnight belongs to the previous day's hours.
4. No clash with an **accepted** booking on the same venue + court:
   `SELECT id FROM bookings WHERE venue_id=? AND court_no=? AND status='accepted' AND start_at < ? AND end_at > ?` (params: new end, new start) → 409 `SLOT_TAKEN`.
5. `total_price = booking_price($venue, $start, $end)`. Ignore any price the app sends.
6. Insert, then `notify($ownerId, 'booking_request', 'New booking request', "$player wants Court $n on $date, $time.", $bookingId)`.

### Bookings: owner side (17, 21–23)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `GET owner/summary.php` | — | `{ week_start, week_slots_booked, week_earnings, week_days: [{ date, slots }], pending_count, pending_requests: [Booking] (newest 5), today: [Booking] }`. This week = Monday–Sunday, accepted bookings on all the owner's grounds |
| ✅ `GET bookings/owner_requests.php` | `status`? (`pending` default / `accepted` / `declined`), `venue_id`? | `{ bookings: [Booking] }` for all the owner's grounds |
| ✅ `POST bookings/respond.php` | `id`, `action` (`accept`/`decline`), `reason`? | `{ booking, auto_declined: [ids] }`. See rules below |
| ✅ `GET bookings/schedule.php` | `venue_id`, `date` | `{ date, venue: Venue, bookings: [Booking] }`, pending and accepted on that date. The app lays out the hour rows (open / booked / pending) |

**`bookings/respond.php` rules:**
- Only the ground's owner, and only while `status = pending`.
- **Accept:** run the clash check from create rule 4 again (409 `SLOT_TAKEN` if another booking was accepted meanwhile). Set `accepted`, `responded_at = NOW()`. Then auto-decline every other **pending** booking that overlaps (reason "Slot was given to another player") and notify those players. Notify this player `booking_accepted`.
- **Decline:** set `declined`, `decline_reason`, `responded_at`. Notify `booking_declined`.
- Do the accept + auto-declines inside one transaction: `db()->begin_transaction()` … `db()->commit()`.

### Grounds: owner side (18–20)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `POST venues/create.php` | `client_uuid`, `name`, `sport`, `address`, `price_standard`, and optionally `description`, `area`, `city`, `latitude`, `longitude`, `pitch_size`, `surface`, `courts`, `facilities` (list), `price_peak`, `peak_start`, `peak_end`, `slot_minutes` (30/60/120), `hours` (JSON list of `{day_of_week, open_time, close_time}`), `blocked_dates` (JSON list of dates) | **201** `{ venue }`. Owner only. Insert venue, hours and blocked dates in one transaction |
| ✅ `POST venues/update.php` | `id` + any field from create, plus `is_active` | `{ venue }`. If `hours` or `blocked_dates` is sent, replace the whole set |
| ✅ `POST venues/upload_photo.php` | `venue_id`, `client_uuid`, `position`, `image` (Base64) | **201** `{ photo: {id, client_uuid, url, position}, venue }`. If `position = 0`, also set `venues.cover_photo_url`. Same `client_uuid` again → return the existing photo |
| ✅ `POST venues/delete_photo.php` | `id` | `{ venue }`. Delete the file with `delete_upload()`. If it was the cover, the next photo becomes the cover |
| ✅ `GET venues/mine.php` | — | `{ venues: [Venue + pending_count] }`, including hidden ones |

### Reviews (07, 13)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `POST reviews/create.php` | `client_uuid`, `booking_id`, `ground_rating` (1–5), `owner_rating` (1–5), `tags`? (list), `comment`? | **201** `{ review }`. The booking must be the player's own, `accepted` and past (`end_at < NOW()`). 409 `ALREADY_REVIEWED` if that booking already has a review with a different `client_uuid`. Then `refresh_venue_rating()` and notify the owner `new_review` |
| ✅ `POST reviews/upload_photo.php` | `review_id`, `client_uuid`, `image` | **201** `{ url }`. Saved with `save_base64_image($b64, 'reviews')` |
| ✅ `GET reviews/list.php` | `venue_id`, `page`? | `{ reviews: [Review], total }` |

### Alerts (15)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `GET notifications/list.php` | — | `{ notifications: [Notification] (newest 50), unread_count }` |
| ✅ `POST notifications/mark_read.php` | `id`, or `all=1` | `{ unread_count }` |

### Sync (one call that refreshes everything)
| Endpoint | Params | Returns |
|---|---|---|
| ✅ `GET sync/pull.php` | `since`? (the `server_time` from the last pull; leave it out for a full download) | see below |

```json
{
  "user": User,
  "stats": Stats,
  "venues": [Venue],             // updated_at > since, including is_active = false (so the phone hides them)
  "my_bookings": [Booking],      // player_id = me, updated_at > since
  "owner_bookings": [Booking],   // bookings on my grounds, updated_at > since (owners only, else [])
  "saved_venue_ids": [1, 3, 6],  // ALWAYS the full list, so unsaving syncs too
  "notifications": [Notification], // updated_at > since
  "unread_count": 2,
  "full": true                    // true when since was left out
}
```
Every endpoint that changes a ground's photos, hours, blocked dates or rating also bumps `venues.updated_at`, so the whole ground comes down again. The server looks back 5 seconds before `since`, so a row saved in the same second as the last pull isn't missed. The phone may get a few rows twice; upserting by id makes that harmless.

### Push notifications (`fcm.php`) ✅
`notify()` stores the alert, and `send_push()` sends it **after** the response has gone to the phone, so the app never waits on Firebase. To switch pushes on, put the service account key at `meydan_api/private/firebase-service-account.json` (Firebase console → Project settings → Service accounts → Generate new private key). Until then, pushes are skipped and alerts still show on the Alerts screen. How `fcm.php` works:
1. Read the service account JSON from `config()['fcm_service_account']`.
2. Build a JWT (header `{"alg":"RS256","typ":"JWT"}`, claims `iss` = client_email, `scope` = `https://www.googleapis.com/auth/firebase.messaging`, `aud` = `https://oauth2.googleapis.com/token`, `iat`, `exp` = iat + 3600), sign it with `openssl_sign(..., OPENSSL_ALGO_SHA256)`, base64url-encode each part.
3. POST `grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=<jwt>` to `https://oauth2.googleapis.com/token` → `access_token`. Cache it in a file for 50 minutes.
4. POST to `https://fcm.googleapis.com/v1/projects/<fcm_project_id>/messages:send` with `Authorization: Bearer <access_token>`:
   ```json
   { "message": { "token": "<fcm token>",
                  "notification": { "title": "…", "body": "…" },
                  "data": { "type": "booking_accepted", "ref_id": "1", "notification_id": "7" },
                  "android": { "priority": "high", "notification": { "channel_id": "bookings" } } } }
   ```
5. If the response says the token is `UNREGISTERED`, set that user's `fcm_token = NULL`.
6. Never let a push failure break the endpoint: catch everything, log it with `error_log()`, carry on.

All `data` values must be strings (FCM's rule). Android channel id: `bookings`.

---

## 4. Phone side: SQLite mirror (Anas)

`MeydanDb` (SQLiteOpenHelper). Same columns as MySQL, with these changes:

| Table | Key | Extra columns for sync |
|---|---|---|
| `venues` | `local_id` INTEGER PK AUTOINCREMENT, `server_id` UNIQUE (null until uploaded) | `client_uuid`, `sync_state`, `sync_error`. `facilities` stored as a comma string |
| `venue_photos` | `local_id`, `server_id` | `venue_local_id`, `url` (server path, null until uploaded), `local_path` (file in app storage), `client_uuid`, `sync_state` |
| `venue_hours` | (`venue_local_id`, `day_of_week`) | — |
| `venue_blocked_dates` | (`venue_local_id`, `blocked_date`) | — |
| `bookings` | `local_id`, `server_id` | all Booking fields (venue name etc. copied in so lists need no join) + `client_uuid`, `sync_state`, `sync_error` |
| `reviews` | `local_id`, `server_id` | `booking_local_id`, `tags` comma string, `client_uuid`, `sync_state` |
| `review_photos` | `local_id` | `review_local_id`, `local_path`, `url`, `client_uuid`, `sync_state` |
| `saved_venues` | `venue_server_id` PK | `saved` (1/0), `sync_state`. Unsave sets `saved = 0`, `sync_state = 1`; delete the row after upload |
| `notifications` | `server_id` PK | — |

Session (token, user JSON, role, `last_sync_at`) lives in SharedPreferences, not SQLite.

**`sync_state`:** 0 = synced · 1 = new, waiting to upload · 2 = edited, waiting to upload · 3 = failed for good (see `sync_error`, e.g. `SLOT_TAKEN`).

### Sync rules (SyncWorker)
1. **Push, in this order:** profile edits → venues (`create`/`update`) → venue photos (need the venue's `server_id`) → bookings → reviews → review photos (need the review's `server_id`) → saved.
2. On success, write the returned `id` into `server_id` and set `sync_state = 0`.
3. 409 / 422 / 403: set `sync_state = 3`, store `error` in `sync_error`, show a local notification ("Slot no longer available"). Don't retry.
4. Timeout / no connection / 500: stop and return `Result.retry()`.
5. **Pull:** `sync/pull.php?since=last_sync_at` → upsert by `server_id`, **but skip any row whose local `sync_state` is 1 or 2** (an unsent local change always wins until it's uploaded). Then save the response's `server_time` as `last_sync_at`.
6. Conflicts: the server wins for anything the other side controls (booking status, venue details for players).
