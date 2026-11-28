<?php
// POST bookings/respond.php — Accept / Decline (screens 21, 22)
// Params: id, action (accept | decline), reason? (shown to the player on decline)
// → { booking, auto_declined: [booking ids] }
// Accepting declines every other pending request for the same court and
// time, and tells those players the slot went to someone else.
require_once __DIR__ . '/../core.php';
require_method('POST');
$owner = require_owner();
require_params(['id', 'action']);

$action = param('action');
if (!in_array($action, ['accept', 'decline'], true)) {
    fail('action must be accept or decline', 400, 'VALIDATION', ['fields' => ['action']]);
}
$reason = param('reason');
if ($reason !== null && mb_strlen($reason) > 200) {
    fail('Reason is too long (max 200 characters)', 400, 'VALIDATION', ['fields' => ['reason']]);
}

db()->begin_transaction();
// Lock the row so two taps (or two owners' devices) can't both answer it.
$b = db_one(BOOKING_SELECT . ' WHERE b.id = ? FOR UPDATE', [param_int('id')]);
if (!$b) {
    db()->rollback();
    fail('Booking not found', 404, 'NOT_FOUND');
}
if ((int) $b['owner_id'] !== (int) $owner['id']) {
    db()->rollback();
    fail('This isn\'t a request for your ground', 403, 'FORBIDDEN');
}
if ($b['status'] !== 'pending') {
    db()->rollback();
    fail("This request is already {$b['status']}", 409, 'ALREADY_ANSWERED');
}
if ($action === 'accept' && strtotime($b['start_at']) <= time()) {
    db()->rollback();
    fail('This request has expired: the slot has already started', 422, 'SLOT_INVALID');
}

$label = slot_label($b['start_at'], $b['end_at']);
$autoDeclined = [];

if ($action === 'accept') {
    if (clashing_booking((int) $b['venue_id'], (int) $b['court_no'], $b['start_at'], $b['end_at'], (int) $b['id'])) {
        db()->rollback();
        fail('You already accepted another booking for this court and time', 409, 'SLOT_TAKEN');
    }
    db_exec("UPDATE bookings SET status = 'accepted', responded_at = NOW() WHERE id = ?", [$b['id']]);

    $others = db_all(
        "SELECT id, player_id, start_at, end_at FROM bookings
          WHERE venue_id = ? AND court_no = ? AND status = 'pending' AND id <> ?
            AND start_at < ? AND end_at > ?
          FOR UPDATE",
        [$b['venue_id'], $b['court_no'], $b['id'], $b['end_at'], $b['start_at']]
    );
    foreach ($others as $o) {
        db_exec("UPDATE bookings SET status = 'declined', decline_reason = ?, responded_at = NOW() WHERE id = ?",
            ['Slot was given to another player', $o['id']]);
        $autoDeclined[] = (int) $o['id'];
    }
    db()->commit();

    notify((int) $b['player_id'], 'booking_accepted', 'Booking accepted',
        "{$b['venue_name']} accepted your request for $label.", (int) $b['id']);
    foreach ($others as $o) {
        notify((int) $o['player_id'], 'booking_declined', 'Slot no longer available',
            "{$b['venue_name']} gave " . slot_label($o['start_at'], $o['end_at']) . ' to another player. Try another time.', (int) $o['id']);
    }
} else {
    db_exec("UPDATE bookings SET status = 'declined', decline_reason = ?, responded_at = NOW() WHERE id = ?", [$reason, $b['id']]);
    db()->commit();
    notify((int) $b['player_id'], 'booking_declined', 'Request declined',
        "{$b['venue_name']} can't take your request for $label." . ($reason ? " Reason: $reason" : ''), (int) $b['id']);
}

ok([
    'booking'       => booking_out(db_one(BOOKING_SELECT . ' WHERE b.id = ?', [$b['id']]), (int) $owner['id']),
    'auto_declined' => $autoDeclined,
]);
