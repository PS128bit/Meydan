# Meydan backend

PHP + MySQL (MariaDB) Web API for the Meydan app, run on XAMPP.

| File | What it is |
|---|---|
| `meydan.sql` | Database schema + demo data. Re-import any time to reset |
| `API.md` | **The contract.** Every endpoint, object shape, error code and the sync rules |
| `meydan_api/` | The PHP API. Copy this folder into XAMPP's `htdocs` |

## Setup (5 minutes)

1. Start **Apache** and **MySQL** in the XAMPP Control Panel.
2. Open `http://localhost/phpmyadmin` → **Import** → choose `meydan.sql` → **Go**. This creates the `meydan` database.
3. Copy the `meydan_api` folder to `A:\xampp\htdocs\meydan_api`.
   (Or, to edit in place from the repo, make a link once from an admin Command Prompt:
   `mklink /J A:\xampp\htdocs\meydan_api "<repo>\backend\meydan_api"`)
4. Open `http://localhost/meydan_api/ping.php`. You should see `"status":"ok","database":"connected"`.

XAMPP's default MySQL login (`root`, no password) is already in `config.php`. If yours is different, create `meydan_api/config.local.php`:
```php
<?php return ['db_user' => 'root', 'db_pass' => 'yourpassword'];
```

Needs PHP 8.1 or newer (any current XAMPP).

## Demo accounts

Password for all of them: `password123`

| Name | Phone | Email | Role |
|---|---|---|---|
| Bilal Ahmed | 0300 1111111 | bilal@meydan.pk | owner (Kickoff Futsal, Margalla Cricket, Spin TT, Grand Courtyard Hall) |
| Sana Malik | 0300 2222222 | — | owner (Smash Padel, Blue Area Squash, Aqua Swim, Studio Nine) |
| Hamza Khan | 0300 3333333 | hamza@meydan.pk | player: has an upcoming match, a pending request, a past reviewed game and one waiting for a rating |
| Ayesha Raza | 0300 4444444 | — | player |
| Usman Tariq | 0300 5555555 | usman@meydan.pk | player |

Booking dates are relative to the day you import, so the demo always has fresh data. Re-import the morning of the demo.

## Testing in Postman

1. `POST http://localhost/meydan_api/auth/login.php`, Body → x-www-form-urlencoded: `identifier` = `03003333333`, `password` = `password123`.
2. Copy `data.token` from the response.
3. For every other request, add the header `X-Auth-Token: <token>`.

## Writing a new endpoint

Copy `auth/me.php` (GET) or `auth/register.php` (POST) as a starting point.

```php
<?php
require_once __DIR__ . '/../core.php';   // settings, db, helpers, formatters, JSON errors
require_method('POST');
$user = require_user();                  // or require_owner()
require_params(['venue_id', 'date']);

$venue = db_one('SELECT * FROM venues WHERE id = ? AND is_active = 1', [param_int('venue_id')]);
if (!$venue) fail('Ground not found', 404, 'NOT_FOUND');

ok(['venue' => venue_out($venue)]);
```

- **Queries:** always `db_one` / `db_all` / `db_value` / `db_insert` / `db_exec` with `?` placeholders. Never put a variable inside the SQL string.
- **Input:** `param()`, `param_int()`, `param_list()`, `parse_date()`, `parse_time()`, `parse_datetime()`, `normalize_phone()`.
- **Output:** `ok([...])` or `fail($message, $httpStatus, 'ERROR_CODE')`, using the codes in API.md.
- **Objects:** always return users, venues, bookings, reviews and notifications through `user_out`, `venues_out`, `booking_out` (with `BOOKING_SELECT`), `reviews_out` and `notification_out` in `format.php`.
- **Images:** `save_base64_image($b64, 'venues' | 'avatars' | 'reviews')` returns the path to store.
- **Alerts + push:** `notify($userId, $type, $title, $body, $refId)`.

## Push notifications

`fcm.php` is ready. To switch pushes on:

1. Firebase console → Project settings → Service accounts → **Generate new private key**.
2. Save the file as `meydan_api/private/firebase-service-account.json`. It's a private key: it's in `.gitignore`, and it must **not** go in the submission zip.
3. That's it. The project id is read from the file. The laptop running XAMPP needs internet to send pushes.

Until the key is there, pushes are skipped and every alert still shows on the Alerts screen. Push errors are written to `A:\xampp\apache\logs\error.log` (search for "Meydan FCM").

## What's where

| Folder | Endpoints |
|---|---|
| `auth/` | register, login, me, update_profile, change_password, save_fcm_token, logout |
| `venues/` | list, detail, slots, create, update, upload_photo, delete_photo, mine |
| `bookings/` | create, mine, detail, cancel, owner_requests, respond, schedule |
| `owner/` | summary |
| `reviews/` | create, upload_photo, list |
| `saved/` | set, list |
| `notifications/` | list, mark_read |
| `sync/` | pull |

Shared code: `core.php` (loads everything), `helpers.php` (input, output, auth, images), `db.php` (queries), `format.php` (JSON shapes, pricing, notify), `logic.php` (opening hours, clash check, ground form), `fcm.php` (push).
