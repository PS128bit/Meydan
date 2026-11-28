<?php
// GET bookings/schedule.php?venue_id=&date=YYYY-MM-DD — Owner schedule (screen 23)
// → { date, venue, is_open, opens_at, closes_at, bookings: [Booking] }
// bookings = pending + accepted inside that day's opening hours (late-night
// hours run past midnight). The app draws open / booked / pending hour rows.
require_once __DIR__ . '/../core.php';
$owner = require_owner();
require_params(['venue_id', 'date']);

$venue = find_own_venue(param_int('venue_id'), $owner);
$date = parse_date(param('date')) ?? fail('date must be YYYY-MM-DD', 400, 'VALIDATION', ['fields' => ['date']]);
$window = opening_window($venue, $date);

$from = $window ? $window['start']->format('Y-m-d H:i:s') : "$date 00:00:00";
$to = $window ? $window['end']->format('Y-m-d H:i:s') : date('Y-m-d 00:00:00', strtotime("$date +1 day"));

$rows = db_all(
    BOOKING_SELECT . " WHERE b.venue_id = ? AND b.status IN ('pending', 'accepted')
                        AND b.start_at < ? AND b.end_at > ?
                      ORDER BY b.court_no, b.start_at",
    [$venue['id'], $to, $from]
);

ok([
    'date'      => $date,
    'venue'     => venue_out($venue),
    'is_open'   => $window !== null,
    'opens_at'  => $window ? $from : null,
    'closes_at' => $window ? $to : null,
    'bookings'  => bookings_out($rows, (int) $owner['id']),
]);
