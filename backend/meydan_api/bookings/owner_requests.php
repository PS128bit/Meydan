<?php
// GET bookings/owner_requests.php?status=pending|accepted|declined&venue_id= — Requests (screen 21)
// → { bookings: [Booking] } across all the owner's grounds (or one, with venue_id)
//   pending:  still waiting and not expired — soonest first
//   accepted: upcoming first (soonest), then past
//   declined: most recently answered first
require_once __DIR__ . '/../core.php';
$owner = require_owner();

$status = param('status', 'pending');
$order = [
    'pending'  => "b.status = 'pending' AND b.end_at >= NOW() ORDER BY b.start_at ASC",
    'accepted' => "b.status = 'accepted' ORDER BY (b.end_at < NOW()), b.start_at ASC",
    'declined' => "b.status IN ('declined', 'cancelled') ORDER BY COALESCE(b.cancelled_at, b.responded_at) DESC",
][$status] ?? fail('status must be pending, accepted or declined', 400, 'VALIDATION');

$params = [$owner['id']];
$venueSql = '';
$venueId = param_int('venue_id');
if ($venueId !== null) {
    find_own_venue($venueId, $owner);
    $venueSql = ' AND b.venue_id = ?';
    $params[] = $venueId;
}

$rows = db_all(BOOKING_SELECT . " WHERE v.owner_id = ?$venueSql AND $order", $params);
ok(['bookings' => bookings_out($rows, (int) $owner['id'])]);
