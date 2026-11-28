<?php
// GET bookings/mine.php?tab=upcoming|pending|past|all — Your matches (screen 11)
// → { bookings: [Booking] }
//   upcoming: accepted, not finished yet — soonest first
//   pending:  waiting for the owner, not finished yet — soonest first
//   past:     finished, or declined/cancelled — latest first
//   all:      everything — latest first
require_once __DIR__ . '/../core.php';
$user = require_user();

$tab = param('tab', 'all');
$filter = [
    'upcoming' => "b.status = 'accepted' AND b.end_at >= NOW() ORDER BY b.start_at ASC",
    'pending'  => "b.status = 'pending' AND b.end_at >= NOW() ORDER BY b.start_at ASC",
    'past'     => "(b.end_at < NOW() OR b.status IN ('declined', 'cancelled')) ORDER BY b.start_at DESC",
    'all'      => "1 = 1 ORDER BY b.start_at DESC",
][$tab] ?? fail('tab must be upcoming, pending, past or all', 400, 'VALIDATION');

$rows = db_all(BOOKING_SELECT . " WHERE b.player_id = ? AND $filter", [$user['id']]);
ok(['bookings' => bookings_out($rows, (int) $user['id'])]);
