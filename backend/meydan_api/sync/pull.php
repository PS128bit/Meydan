<?php
// GET sync/pull.php?since= — everything that changed for this user.
// Leave out since for a full download (first launch after login).
// Save the response's server_time and send it as since next time.
// → { user, stats, venues, my_bookings, owner_bookings, saved_venue_ids,
//     notifications, unread_count, full }
require_once __DIR__ . '/../core.php';
$user = require_user();
$uid = (int) $user['id'];

$since = param('since');
if ($since !== null) {
    $since = parse_datetime($since) ?? fail('since must be YYYY-MM-DD HH:MM:SS', 400, 'VALIDATION', ['fields' => ['since']]);
}
// Rows written in the same second as the last pull would be missed by
// "updated_at > since", so look back a little. Duplicates are harmless:
// the phone upserts by id.
$after = $since === null ? '1970-01-01 00:00:00' : date('Y-m-d H:i:s', strtotime($since) - 5);

// Full download: active grounds only. Incremental: anything changed,
// including grounds that were hidden (is_active = false → phone removes them).
$venues = $since === null
    ? db_all('SELECT * FROM venues WHERE is_active = 1 OR owner_id = ?', [$uid])
    : db_all('SELECT * FROM venues WHERE updated_at > ?', [$after]);

$myBookings = db_all(BOOKING_SELECT . ' WHERE b.player_id = ? AND b.updated_at > ? ORDER BY b.start_at DESC', [$uid, $after]);
$ownerBookings = $user['role'] === 'owner'
    ? db_all(BOOKING_SELECT . ' WHERE v.owner_id = ? AND b.updated_at > ? ORDER BY b.start_at DESC', [$uid, $after])
    : [];

$notifications = db_all(
    'SELECT * FROM notifications WHERE user_id = ? AND updated_at > ? ORDER BY created_at DESC LIMIT 100',
    [$uid, $after]
);

ok([
    'full'            => $since === null,
    'user'            => user_out($user),
    'stats'           => user_stats($uid),
    'venues'          => venues_out($venues),
    'my_bookings'     => bookings_out($myBookings, $uid),
    'owner_bookings'  => bookings_out($ownerBookings, $uid),
    'saved_venue_ids' => array_map('intval', array_column(
        db_all('SELECT venue_id FROM saved_venues WHERE user_id = ? ORDER BY created_at DESC', [$uid]), 'venue_id')),
    'notifications'   => array_map('notification_out', $notifications),
    'unread_count'    => (int) db_value('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$uid]),
]);
