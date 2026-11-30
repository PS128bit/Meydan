# Meydan

Venue booking app for sports grounds, courts and event spaces in Islamabad and Rawalpindi: futsal, cricket, padel, squash, table tennis, swimming, event halls and workshop spaces. Players find a ground, pick a slot and send a request; the ground owner accepts or declines it.

Software for Mobile Devices semester project, Fall 2026, FAST NUCES Islamabad. **Team Supernova:** Muhammad Anas (23I-0853), Abdul Hadi (23I-0707), Umair Abdullah (23i-0742).

## Mandatory features: where they are

| Requirement | In Meydan | How it works |
|---|---|---|
| Local storage, offline | Home, search, ground details, bookings, saved grounds and alerts all open with no internet | SQLite (`data/local/MeydanDb.kt`) holds a copy of the user's data; every screen reads from it |
| Data sync when back online | A request, review, saved heart or new ground made offline shows **Waiting to sync**, then uploads by itself | `sync_state` column + `SyncEngine` (push pending rows, then pull changes since the last sync). WorkManager (`SyncWorker`) waits for the network even if the app is closed |
| Cloud storage | An owner adds a ground on one phone; players see it on theirs | PHP Web API + MySQL (`backend/`) |
| Images GET/POST via Web API | Ground photos (owner), review photos and profile photo | Photos shrunk to 1280 px JPEG, sent as Base64 to `upload_photo.php`, stored in `uploads/`; shown with Glide from the server URL |
| Lists and search boxes | Home, search results + filters, bookings, saved, alerts, owner requests and schedule | RecyclerViews. Search asks the server (`venues/list.php`) when online and searches SQLite when offline |
| Sign up / log in with email or mobile | Sign up needs a phone number, email is optional (add it later in Profile). Log in with either | `auth/register.php`, `auth/login.php`; passwords hashed with `password_hash` |
| Push notifications | Owner: new request, cancellation, new review. Player: accepted, declined | Firebase Cloud Messaging; the server sends through the FCM HTTP v1 API (`backend/meydan_api/fcm.php`). Every push is also saved for the Alerts screen |

## Project structure

```
Meydan/
  app/                         Android app (Kotlin, XML layouts)
    src/main/java/com/supernova/meydan/
      MeydanApp.kt             start-up: database, API client, Firebase, sync on reconnect
      data/                    models (Models.kt), session (Session.kt)
      data/local/              SQLite database + DAOs (offline copy)
      data/remote/Api.kt       Volley client for the PHP API
      sync/                    SyncEngine (push + pull), SyncWorker (WorkManager)
      push/                    Firebase messaging service, notifications
      ui/auth|player|owner/    the 23 screens
      util/                    dates/prices, images, network state
  backend/
    meydan.sql                 MySQL schema + demo data
    API.md                     API contract: every endpoint, JSON shape and the sync rules
    meydan_api/                PHP Web API (copy or link into XAMPP htdocs)
```

## Running it

### 1. Server (XAMPP)

1. Start **Apache** and **MySQL** in XAMPP.
2. phpMyAdmin → **Import** → `backend/meydan.sql`. Re-import any time to reset the demo data (booking dates are relative to the import day).
3. Put `backend/meydan_api` in XAMPP's `htdocs` (copy it, or link it: `mklink /J <xampp>\htdocs\meydan_api "<repo>\backend\meydan_api"`).
4. Open `http://localhost/meydan_api/ping.php`. It should say `"status":"ok"`.
5. Push notifications: put the Firebase service account key at `backend/meydan_api/private/firebase-service-account.json`. It is a private key and is **not** included in the repository or the submission.

More detail in `backend/README.md`.

### 2. App

1. Open the `Meydan` folder in Android Studio and run it on a phone or emulator.
2. Emulator: works as is (`http://10.0.2.2/meydan_api/`).
3. Real phone: connect the laptop to the phone's hotspot (or the same Wi-Fi), find the laptop's IPv4 with `ipconfig`, then in the app **long-press "Log in"** and enter `http://<laptop IPv4>/meydan_api/`. If the phone can't open `http://<laptop IPv4>/meydan_api/ping.php` in Chrome, allow **Apache HTTP Server** through Windows Firewall.

### Demo accounts

Password for all: `password123`

| Name | Phone | Role |
|---|---|---|
| Hamza Khan | 0300 3333333 (or hamza@meydan.pk) | player with an upcoming match, a pending request and past games |
| Bilal Ahmed | 0300 1111111 | owner: Kickoff Futsal, Margalla Cricket, Spin TT, Grand Courtyard Hall |
| Sana Malik | 0300 2222222 | owner: Smash Padel, Blue Area Squash, Aqua Swim, Studio Nine |

## Demo walkthrough

1. Log in as Hamza with his **phone**; later log in with his **email**.
2. Search "futsal", use the filters, open Kickoff Futsal Arena, save it.
3. **Airplane mode on**, close and reopen the app: everything still shows.
4. Still offline: send a booking request → **Waiting to sync**.
5. **Airplane mode off**: it uploads by itself → **Pending**; the row appears in phpMyAdmin.
6. The owner accepts (owner account on a second phone, or `bookings/respond.php` in Postman) → the player gets a **push notification**; the owner's number unlocks.
7. Owner adds a ground with photos → it appears for players with the photos from the server.
8. Rate a past game with a photo.

## Screens

All 23 screens from the Assignment 1 Figma design: the player app (01–16) and the ground owner app (17–23).

| # | Screen | Layout | Activity |
|---|--------|--------|----------|
| 01 | Splash | `activity_splash.xml` | `ui.auth.SplashActivity` |
| 02 | Log in (phone or email + password) | `activity_login.xml` | `ui.auth.LoginActivity` |
| 03 | Sign up (phone required, email optional) | `activity_signup.xml` | `ui.auth.SignupActivity` |
| 04 | Home | `activity_home.xml` | `ui.player.HomeActivity` |
| 05 | Search results | `activity_search_results.xml` | `ui.player.SearchResultsActivity` |
| 06 | Filters | `activity_filters.xml` | `ui.player.FiltersActivity` |
| 07 | Ground details | `activity_venue_details.xml` | `ui.player.VenueDetailsActivity` |
| 08 | Pick a slot | `activity_pick_slot.xml` | `ui.player.PickSlotActivity` |
| 09 | Send request | `activity_send_request.xml` | `ui.player.SendRequestActivity` |
| 10 | Request sent | `activity_request_sent.xml` | `ui.player.RequestSentActivity` |
| 11 | Your matches (my bookings) | `activity_my_bookings.xml` | `ui.player.MyBookingsActivity` |
| 12 | Booking details | `activity_booking_details.xml` | `ui.player.BookingDetailsActivity` |
| 13 | Rate your game | `activity_rate_game.xml` | `ui.player.RateGameActivity` |
| 14 | Saved grounds | `activity_saved.xml` | `ui.player.SavedActivity` |
| 15 | Alerts (notifications) | `activity_notifications.xml` | `ui.player.NotificationsActivity` |
| 16 | Profile | `activity_profile.xml` | `ui.player.ProfileActivity` |
| 17 | Owner home | `activity_owner_home.xml` | `ui.owner.OwnerHomeActivity` |
| 18 | Add ground: details | `activity_owner_add_ground_details.xml` | `ui.owner.AddGroundDetailsActivity` |
| 19 | Add ground: photos and price | `activity_owner_add_ground_photos.xml` | `ui.owner.AddGroundPhotosActivity` |
| 20 | Add ground: availability | `activity_owner_add_ground_availability.xml` | `ui.owner.AddGroundAvailabilityActivity` |
| 21 | Requests | `activity_owner_requests.xml` | `ui.owner.OwnerRequestsActivity` |
| 22 | Request details | `activity_owner_request_details.xml` | `ui.owner.OwnerRequestDetailsActivity` |
| 23 | Schedule | `activity_owner_schedule.xml` | `ui.owner.OwnerScheduleActivity` |

Owners don't have a Profile tab: tap the greeting on Owner home to switch to player mode or log out. Players switch to owner mode from Profile → "Own a ground?".

### Design system

- **Colours** (`values/colors.xml`): emerald mint, obsidian, charcoal, slate, vault yellow, soft mist.
- **Fonts** (`res/font`): Bricolage Grotesque (headlines), Space Grotesk (prices, dates, times), Inter (body).
- **Styles** (`values/styles.xml`): text styles, buttons, inputs, cards, chips, status badges, nav bar.
- **Drawables**: stroke icons, sport court drawings used as photo placeholders, shapes.

Lists use `RecyclerView` with `tools:listitem`, and sample data uses `tools:text`, so the Design preview shows realistic content.

## Build

Android Studio, AGP 9.3.3 (built-in Kotlin), Gradle 9.5.0, JDK 17–25. compileSdk 35, minSdk 26.
Libraries: Volley (API calls), Glide (images), WorkManager (background sync), Firebase Cloud Messaging (push). Firebase is set up in code in `MeydanApp.kt` (values from `app/google-services.json`).
