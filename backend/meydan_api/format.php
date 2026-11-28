<?php
// Turns database rows into the JSON objects described in API.md.
// Every endpoint returns users, venues, bookings, reviews and
// notifications through these functions, so the shapes never drift.

const SPORTS = ['futsal', 'cricket', 'padel', 'squash', 'table_tennis', 'swimming', 'event_hall', 'workshop'];
const FACILITIES = ['parking', 'floodlights', 'changing_rooms', 'water', 'indoor', 'washrooms', 'cafe'];
const REVIEW_TAGS = ['good_turf', 'bright_lights', 'clean', 'easy_parking', 'overpriced', 'quick_replies', 'friendly', 'on_time'];

function csv_list(?string $s): array
{
    return ($s === null || $s === '') ? [] : explode(',', $s);
}

function hhmm(?string $time): ?string
{
    return $time === null ? null : substr($time, 0, 5);
}

// ------------------------------- users -------------------------------

/** Public profile. Never includes password_hash, api_token or fcm_token. */
function user_out(array $u): array
{
    return [
        'id'         => (int) $u['id'],
        'name'       => $u['name'],
        'phone'      => $u['phone'],
        'email'      => $u['email'],
        'role'       => $u['role'],
        'avatar_url' => $u['avatar_url'],
        'created_at' => $u['created_at'],
        'updated_at' => $u['updated_at'],
    ];
}

/** Profile screen numbers for a player. */
function user_stats(int $userId): array
{
    $row = db_one(
        "SELECT COUNT(*) AS games, COUNT(DISTINCT venue_id) AS grounds
           FROM bookings
          WHERE player_id = ? AND status = 'accepted' AND end_at < NOW()",
        [$userId]
    );
    return [
        'games_played'   => (int) $row['games'],
        'grounds_played' => (int) $row['grounds'],
        'reviews_posted' => (int) db_value('SELECT COUNT(*) FROM reviews WHERE player_id = ?', [$userId]),
    ];
}

// ------------------------------- venues ------------------------------

/**
 * Venue rows (SELECT * FROM venues …) → full venue objects, with photos,
 * opening hours and blocked dates attached. Loads the children for all
 * venues in three queries, not three per venue.
 */
function venues_out(array $rows): array
{
    if (!$rows) {
        return [];
    }
    $ids = array_map(fn($r) => (int) $r['id'], $rows);
    $in = placeholders(count($ids));

    $photos = $hours = $blocked = [];
    foreach (db_all("SELECT id, client_uuid, venue_id, url, position FROM venue_photos
                      WHERE venue_id IN ($in) ORDER BY position, id", $ids) as $p) {
        $photos[$p['venue_id']][] = [
            'id' => (int) $p['id'], 'client_uuid' => $p['client_uuid'],
            'url' => $p['url'], 'position' => (int) $p['position'],
        ];
    }
    foreach (db_all("SELECT venue_id, day_of_week, open_time, close_time FROM venue_hours
                      WHERE venue_id IN ($in) ORDER BY day_of_week", $ids) as $h) {
        $hours[$h['venue_id']][] = [
            'day_of_week' => (int) $h['day_of_week'],
            'open_time'   => hhmm($h['open_time']),
            'close_time'  => hhmm($h['close_time']),
        ];
    }
    foreach (db_all("SELECT venue_id, blocked_date FROM venue_blocked_dates
                      WHERE venue_id IN ($in) AND blocked_date >= CURDATE()
                      ORDER BY blocked_date", $ids) as $b) {
        $blocked[$b['venue_id']][] = $b['blocked_date'];
    }

    return array_map(fn($v) => venue_fields($v) + [
        'photos'        => $photos[$v['id']] ?? [],
        'hours'         => $hours[$v['id']] ?? [],
        'blocked_dates' => $blocked[$v['id']] ?? [],
    ], $rows);
}

function venue_out(array $row): array
{
    return venues_out([$row])[0];
}

function venue_fields(array $v): array
{
    $out = [
        'id'              => (int) $v['id'],
        'client_uuid'     => $v['client_uuid'],
        'owner_id'        => (int) $v['owner_id'],
        'name'            => $v['name'],
        'sport'           => $v['sport'],
        'description'     => $v['description'],
        'address'         => $v['address'],
        'area'            => $v['area'],
        'city'            => $v['city'],
        'latitude'        => $v['latitude'] === null ? null : (float) $v['latitude'],
        'longitude'       => $v['longitude'] === null ? null : (float) $v['longitude'],
        'pitch_size'      => $v['pitch_size'],
        'surface'         => $v['surface'],
        'courts'          => (int) $v['courts'],
        'facilities'      => csv_list($v['facilities']),
        'price_standard'  => (int) $v['price_standard'],
        'price_peak'      => $v['price_peak'] === null ? null : (int) $v['price_peak'],
        'peak_start'      => hhmm($v['peak_start']),
        'peak_end'        => hhmm($v['peak_end']),
        'slot_minutes'    => (int) $v['slot_minutes'],
        'cover_photo_url' => $v['cover_photo_url'],
        'rating_avg'      => (float) $v['rating_avg'],
        'rating_count'    => (int) $v['rating_count'],
        'is_active'       => (bool) $v['is_active'],
        'created_at'      => $v['created_at'],
        'updated_at'      => $v['updated_at'],
    ];
    if (array_key_exists('distance_km', $v)) {
        $out['distance_km'] = $v['distance_km'] === null ? null : round((float) $v['distance_km'], 1);
    }
    return $out;
}

/**
 * Price for one booking, worked out on the server (never trust the app's
 * total). Each hour inside peak_start–peak_end costs price_peak.
 */
function booking_price(array $venue, string $startAt, string $endAt): int
{
    $start = new DateTime($startAt);
    $end = new DateTime($endAt);
    $slot = max(15, (int) $venue['slot_minutes']);
    $hasPeak = $venue['price_peak'] !== null && $venue['peak_start'] !== null && $venue['peak_end'] !== null;
    $total = 0.0;
    for ($t = clone $start; $t < $end; $t->modify("+$slot minutes")) {
        $rate = (int) $venue['price_standard'];
        if ($hasPeak) {
            $hm = $t->format('H:i:s');
            $ps = $venue['peak_start'];
            $pe = $venue['peak_end'];
            $inPeak = $ps <= $pe ? ($hm >= $ps && $hm < $pe) : ($hm >= $ps || $hm < $pe);
            if ($inPeak) {
                $rate = (int) $venue['price_peak'];
            }
        }
        $total += $rate * $slot / 60;
    }
    return (int) round($total);
}

// ------------------------------ bookings -----------------------------

/** Use this SELECT for every booking query so the joined columns are there. */
const BOOKING_SELECT = "
    SELECT b.*,
           v.name AS venue_name, v.sport AS venue_sport, v.address AS venue_address,
           v.cover_photo_url AS venue_cover_photo_url, v.owner_id,
           p.name AS player_name, p.phone AS player_phone, p.avatar_url AS player_avatar_url,
           o.name AS owner_name, o.phone AS owner_phone,
           (SELECT r.id FROM reviews r WHERE r.booking_id = b.id) AS review_id
      FROM bookings b
      JOIN venues v ON v.id = b.venue_id
      JOIN users  p ON p.id = b.player_id
      JOIN users  o ON o.id = v.owner_id";

/**
 * $viewerId decides what phone numbers are shown: the owner always sees
 * the player's number; the player sees the owner's number only once the
 * booking is accepted ("shared once your booking is confirmed").
 */
function booking_out(array $b, int $viewerId): array
{
    $isOwner = (int) $b['owner_id'] === $viewerId;
    return [
        'id'                    => (int) $b['id'],
        'client_uuid'           => $b['client_uuid'],
        'venue_id'              => (int) $b['venue_id'],
        'venue_name'            => $b['venue_name'],
        'venue_sport'           => $b['venue_sport'],
        'venue_address'         => $b['venue_address'],
        'venue_cover_photo_url' => $b['venue_cover_photo_url'],
        'player_id'             => (int) $b['player_id'],
        'player_name'           => $b['player_name'],
        'player_phone'          => $isOwner ? $b['player_phone'] : null,
        'player_avatar_url'     => $b['player_avatar_url'],
        'owner_id'              => (int) $b['owner_id'],
        'owner_name'            => $b['owner_name'],
        'owner_phone'           => ($isOwner || $b['status'] === 'accepted') ? $b['owner_phone'] : null,
        'court_no'              => (int) $b['court_no'],
        'start_at'              => $b['start_at'],
        'end_at'                => $b['end_at'],
        'players'               => (int) $b['players'],
        'note'                  => $b['note'],
        'total_price'           => (int) $b['total_price'],
        'status'                => $b['status'],
        'decline_reason'        => $b['decline_reason'],
        'responded_at'          => $b['responded_at'],
        'cancelled_at'          => $b['cancelled_at'],
        'is_past'               => strtotime($b['end_at']) < time(),
        'review_id'             => $b['review_id'] === null ? null : (int) $b['review_id'],
        'created_at'            => $b['created_at'],
        'updated_at'            => $b['updated_at'],
    ];
}

function bookings_out(array $rows, int $viewerId): array
{
    return array_map(fn($b) => booking_out($b, $viewerId), $rows);
}

// ------------------------------- reviews -----------------------------

/** Rows from: SELECT r.*, u.name AS player_name, u.avatar_url AS player_avatar_url FROM reviews r JOIN users u … */
function reviews_out(array $rows): array
{
    if (!$rows) {
        return [];
    }
    $ids = array_map(fn($r) => (int) $r['id'], $rows);
    $photos = [];
    foreach (db_all('SELECT review_id, url FROM review_photos WHERE review_id IN (' . placeholders(count($ids)) . ')
                     ORDER BY position, id', $ids) as $p) {
        $photos[$p['review_id']][] = $p['url'];
    }
    return array_map(fn($r) => [
        'id'                => (int) $r['id'],
        'client_uuid'       => $r['client_uuid'],
        'booking_id'        => (int) $r['booking_id'],
        'venue_id'          => (int) $r['venue_id'],
        'player_id'         => (int) $r['player_id'],
        'player_name'       => $r['player_name'],
        'player_avatar_url' => $r['player_avatar_url'],
        'ground_rating'     => (int) $r['ground_rating'],
        'owner_rating'      => (int) $r['owner_rating'],
        'tags'              => csv_list($r['tags']),
        'comment'           => $r['comment'],
        'photos'            => $photos[$r['id']] ?? [],
        'created_at'        => $r['created_at'],
    ], $rows);
}

/** Recalculate a venue's rating after a review is added or removed. */
function refresh_venue_rating(int $venueId): void
{
    db_exec(
        'UPDATE venues SET
            rating_avg   = (SELECT COALESCE(ROUND(AVG(ground_rating), 1), 0) FROM reviews WHERE venue_id = ?),
            rating_count = (SELECT COUNT(*) FROM reviews WHERE venue_id = ?)
          WHERE id = ?',
        [$venueId, $venueId, $venueId]
    );
}

// ---------------------------- notifications --------------------------

function notification_out(array $n): array
{
    return [
        'id'         => (int) $n['id'],
        'type'       => $n['type'],
        'title'      => $n['title'],
        'body'       => $n['body'],
        'ref_id'     => $n['ref_id'] === null ? null : (int) $n['ref_id'],
        'is_read'    => (bool) $n['is_read'],
        'created_at' => $n['created_at'],
        'updated_at' => $n['updated_at'],
    ];
}

/**
 * Save an alert for the Alerts screen and push it to the user's phone.
 * Call this wherever the API changes something another user should hear
 * about (new request, accepted, declined, cancelled, new review).
 */
function notify(int $userId, string $type, string $title, string $body, ?int $refId = null): void
{
    $id = db_insert(
        'INSERT INTO notifications (user_id, type, title, body, ref_id) VALUES (?, ?, ?, ?, ?)',
        [$userId, $type, $title, $body, $refId]
    );
    if (function_exists('send_push')) {   // defined in fcm.php
        $token = db_value('SELECT fcm_token FROM users WHERE id = ?', [$userId]);
        if ($token) {
            // Sent after the response goes out (see send_json in helpers.php).
            push_queue(['token' => $token, 'title' => $title, 'body' => $body, 'data' => [
                'type' => $type, 'ref_id' => (string) ($refId ?? ''), 'notification_id' => (string) $id,
            ]]);
        }
    }
}
