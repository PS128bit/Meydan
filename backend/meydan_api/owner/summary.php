<?php
// GET owner/summary.php — Owner home (screen 17)
// → { week_start, week_slots_booked, week_earnings, week_days: [{date, slots}],
//     pending_count, pending_requests: [Booking] (newest 5), today: [Booking] }
// "This week" = Monday–Sunday, accepted bookings on all the owner's grounds.
require_once __DIR__ . '/../core.php';
$owner = require_owner();
$oid = (int) $owner['id'];

$today = new DateTime('today');
$monday = (clone $today)->modify('-' . ((int) $today->format('N') - 1) . ' days');
$nextMonday = (clone $monday)->modify('+7 days');
$ws = $monday->format('Y-m-d 00:00:00');
$we = $nextMonday->format('Y-m-d 00:00:00');

$week = db_all(
    "SELECT DATE(b.start_at) AS d,
            SUM(TIMESTAMPDIFF(MINUTE, b.start_at, b.end_at) / v.slot_minutes) AS slots,
            SUM(b.total_price) AS earnings
       FROM bookings b JOIN venues v ON v.id = b.venue_id
      WHERE v.owner_id = ? AND b.status = 'accepted' AND b.start_at >= ? AND b.start_at < ?
      GROUP BY DATE(b.start_at)",
    [$oid, $ws, $we]
);
$byDay = array_column($week, null, 'd');
$days = [];
for ($d = clone $monday; $d < $nextMonday; $d->modify('+1 day')) {
    $key = $d->format('Y-m-d');
    $days[] = ['date' => $key, 'slots' => (int) round($byDay[$key]['slots'] ?? 0)];
}

$pending = db_all(
    BOOKING_SELECT . " WHERE v.owner_id = ? AND b.status = 'pending' AND b.end_at >= NOW()
                      ORDER BY b.created_at DESC",
    [$oid]
);
$todayRows = db_all(
    BOOKING_SELECT . " WHERE v.owner_id = ? AND b.status IN ('pending', 'accepted')
                        AND b.start_at >= ? AND b.start_at < ?
                      ORDER BY b.start_at",
    [$oid, $today->format('Y-m-d 00:00:00'), (clone $today)->modify('+1 day')->format('Y-m-d 00:00:00')]
);

ok([
    'week_start'        => $monday->format('Y-m-d'),
    'week_slots_booked' => array_sum(array_column($days, 'slots')),
    'week_earnings'     => (int) array_sum(array_column($week, 'earnings')),
    'week_days'         => $days,
    'pending_count'     => count($pending),
    'pending_requests'  => bookings_out(array_slice($pending, 0, 5), $oid),
    'today'             => bookings_out($todayRows, $oid),
]);
