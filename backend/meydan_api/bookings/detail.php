<?php
// GET bookings/detail.php?id= — Booking details (12) / Request details (22)
// → { booking }. Only the player or the ground's owner can see it.
require_once __DIR__ . '/../core.php';
$user = require_user();
require_params(['id']);

$b = find_booking(param_int('id'), $user);
ok(['booking' => booking_out($b, (int) $user['id'])]);
