<?php
// GET venues/slots.php?venue_id=&date=YYYY-MM-DD — Pick a slot (screen 08)
// → { date, is_open, is_blocked, open_time, close_time, slot_minutes, courts,
//     taken: [{ court_no, start_at, end_at, status, is_mine }] }
// "taken" = accepted bookings, plus this player's own pending requests.
// Late-night hours run into the next day, so taken can include
// slots after midnight.
require_once __DIR__ . '/../core.php';
$user = require_user();
require_params(['venue_id', 'date']);

$venue = find_venue(param_int('venue_id'), $user);
$date = parse_date(param('date')) ?? fail('date must be YYYY-MM-DD', 400, 'VALIDATION', ['fields' => ['date']]);

$blocked = (bool) db_value('SELECT 1 FROM venue_blocked_dates WHERE venue_id = ? AND blocked_date = ?', [$venue['id'], $date]);
$window = opening_window($venue, $date);

$from = $window ? $window['start']->format('Y-m-d H:i:s') : "$date 00:00:00";
$to = $window ? $window['end']->format('Y-m-d H:i:s') : date('Y-m-d 00:00:00', strtotime("$date +1 day"));

$rows = db_all(
    "SELECT court_no, start_at, end_at, status, player_id FROM bookings
      WHERE venue_id = ? AND start_at < ? AND end_at > ?
        AND (status = 'accepted' OR (status = 'pending' AND player_id = ?))
      ORDER BY court_no, start_at",
    [$venue['id'], $to, $from, $user['id']]
);

ok([
    'date'         => $date,
    'is_open'      => $window !== null,
    'is_blocked'   => $blocked,
    'open_time'    => $window ? $window['start']->format('H:i') : null,
    'close_time'   => $window ? $window['end']->format('H:i') : null,
    'opens_at'     => $window ? $window['start']->format('Y-m-d H:i:s') : null,
    'closes_at'    => $window ? $window['end']->format('Y-m-d H:i:s') : null,
    'slot_minutes' => (int) $venue['slot_minutes'],
    'courts'       => (int) $venue['courts'],
    'price_standard' => (int) $venue['price_standard'],
    'price_peak'   => $venue['price_peak'] === null ? null : (int) $venue['price_peak'],
    'peak_start'   => hhmm($venue['peak_start']),
    'peak_end'     => hhmm($venue['peak_end']),
    'taken'        => array_map(fn($b) => [
        'court_no' => (int) $b['court_no'],
        'start_at' => $b['start_at'],
        'end_at'   => $b['end_at'],
        'status'   => $b['status'],
        'is_mine'  => (int) $b['player_id'] === (int) $user['id'],
    ], $rows),
]);
