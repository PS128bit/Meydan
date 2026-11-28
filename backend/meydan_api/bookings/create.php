<?php
// POST bookings/create.php — Send request (screen 09)
// Params: client_uuid, venue_id, court_no, start_at, end_at, players?, note?
// 201 → { booking }   (200 with the existing booking if client_uuid was already used)
// 409 SLOT_TAKEN, 422 SLOT_INVALID, 403 FORBIDDEN (own ground)
// The server works out total_price; anything the app sends is ignored.
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['client_uuid', 'venue_id', 'court_no', 'start_at', 'end_at']);

$uuid = strtolower(param('client_uuid'));
if (!is_uuid($uuid)) {
    fail('client_uuid must be a UUID', 400, 'VALIDATION', ['fields' => ['client_uuid']]);
}

// Retried upload from the sync worker: return what was saved the first time.
$existing = db_one(BOOKING_SELECT . ' WHERE b.client_uuid = ?', [$uuid]);
if ($existing) {
    if ((int) $existing['player_id'] !== (int) $user['id']) {
        fail('client_uuid already used', 409, 'DUPLICATE');
    }
    ok(['booking' => booking_out($existing, (int) $user['id'])]);
}

$venue = find_venue(param_int('venue_id'), $user);
if ((int) $venue['owner_id'] === (int) $user['id']) {
    fail('You can\'t book your own ground', 403, 'FORBIDDEN');
}

$start = parse_datetime(param('start_at')) ?? fail('start_at must be YYYY-MM-DD HH:MM:SS', 400, 'VALIDATION', ['fields' => ['start_at']]);
$end = parse_datetime(param('end_at')) ?? fail('end_at must be YYYY-MM-DD HH:MM:SS', 400, 'VALIDATION', ['fields' => ['end_at']]);
$court = param_int('court_no');

$problem = slot_problem($venue, $court, $start, $end);
if ($problem) {
    fail($problem, 422, 'SLOT_INVALID');
}

$players = param_int('players', 10);
if ($players < 1 || $players > 500) {
    fail('players must be between 1 and 500', 400, 'VALIDATION', ['fields' => ['players']]);
}
$note = param('note');
if ($note !== null && mb_strlen($note) > 300) {
    fail('Message is too long (max 300 characters)', 400, 'VALIDATION', ['fields' => ['note']]);
}

db()->begin_transaction();
if (clashing_booking((int) $venue['id'], $court, $start, $end)) {
    db()->rollback();
    fail('Someone already has this slot. Pick another time.', 409, 'SLOT_TAKEN');
}
$id = db_insert(
    'INSERT INTO bookings (client_uuid, venue_id, player_id, court_no, start_at, end_at, players, note, total_price)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
    [$uuid, $venue['id'], $user['id'], $court, $start, $end, $players, $note, booking_price($venue, $start, $end)]
);
db()->commit();

notify(
    (int) $venue['owner_id'], 'booking_request', 'New booking request',
    "{$user['name']} wants Court $court " . slot_label($start, $end) . " at {$venue['name']}.",
    $id
);

ok(['booking' => booking_out(db_one(BOOKING_SELECT . ' WHERE b.id = ?', [$id]), (int) $user['id'])], 201);
