<?php
// POST bookings/cancel.php — "Cancel booking" (screen 12)
// Params: id   → { booking }
// A pending request can be withdrawn any time before it starts.
// An accepted booking can be cancelled up to 6 hours before the match.
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['id']);

$b = find_booking(param_int('id'), $user);
if ((int) $b['player_id'] !== (int) $user['id']) {
    fail('Only the player who booked can cancel', 403, 'FORBIDDEN');
}
if (!in_array($b['status'], ['pending', 'accepted'], true)) {
    fail("This booking is already {$b['status']}", 409, 'ALREADY_ANSWERED');
}
$hoursLeft = (strtotime($b['start_at']) - time()) / 3600;
if ($hoursLeft <= 0 || ($b['status'] === 'accepted' && $hoursLeft < 6)) {
    fail('Bookings can only be cancelled up to 6 hours before the match', 403, 'TOO_LATE_TO_CANCEL');
}

db_exec("UPDATE bookings SET status = 'cancelled', cancelled_at = NOW() WHERE id = ?", [$b['id']]);
notify(
    (int) $b['owner_id'], 'booking_cancelled', 'Booking cancelled',
    "{$user['name']} cancelled Court {$b['court_no']} " . slot_label($b['start_at'], $b['end_at']) . " at {$b['venue_name']}.",
    (int) $b['id']
);

ok(['booking' => booking_out(db_one(BOOKING_SELECT . ' WHERE b.id = ?', [$b['id']]), (int) $user['id'])]);
