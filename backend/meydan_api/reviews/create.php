<?php
// POST reviews/create.php — Rate your game (screen 13)
// Params: client_uuid, booking_id, ground_rating (1–5), owner_rating (1–5), tags?, comment?
// 201 → { review }   (200 with the existing review if client_uuid was already used)
// Only for the player's own accepted booking, after it has ended.
// Photos are uploaded afterwards with reviews/upload_photo.php.
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['client_uuid', 'booking_id', 'ground_rating', 'owner_rating']);

$reviewSelect = 'SELECT r.*, u.name AS player_name, u.avatar_url AS player_avatar_url
                   FROM reviews r JOIN users u ON u.id = r.player_id';

$uuid = strtolower(param('client_uuid'));
if (!is_uuid($uuid)) {
    fail('client_uuid must be a UUID', 400, 'VALIDATION', ['fields' => ['client_uuid']]);
}
$existing = db_one("$reviewSelect WHERE r.client_uuid = ?", [$uuid]);
if ($existing) {
    if ((int) $existing['player_id'] !== (int) $user['id']) {
        fail('client_uuid already used', 409, 'DUPLICATE');
    }
    ok(['review' => reviews_out([$existing])[0]]);
}

$b = find_booking(param_int('booking_id'), $user);
if ((int) $b['player_id'] !== (int) $user['id']) {
    fail('Only the player who booked can review', 403, 'FORBIDDEN');
}
if ($b['status'] !== 'accepted' || strtotime($b['end_at']) > time()) {
    fail('You can rate a game once you\'ve played it', 403, 'FORBIDDEN');
}
if ($b['review_id'] !== null) {
    fail('You already rated this game', 409, 'ALREADY_REVIEWED');
}

$ground = param_int('ground_rating');
$ownerRating = param_int('owner_rating');
foreach (['ground_rating' => $ground, 'owner_rating' => $ownerRating] as $f => $v) {
    if ($v < 1 || $v > 5) {
        fail("$f must be 1 to 5", 400, 'VALIDATION', ['fields' => [$f]]);
    }
}
$tags = param_list('tags') ?? [];
$unknown = array_diff($tags, REVIEW_TAGS);
if ($unknown) {
    fail('Unknown tags: ' . implode(', ', $unknown), 400, 'VALIDATION', ['fields' => ['tags']]);
}
$comment = param('comment');
if ($comment !== null && mb_strlen($comment) > 1000) {
    fail('Review is too long (max 1000 characters)', 400, 'VALIDATION', ['fields' => ['comment']]);
}

$id = db_insert(
    'INSERT INTO reviews (client_uuid, booking_id, venue_id, player_id, ground_rating, owner_rating, tags, comment)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
    [$uuid, $b['id'], $b['venue_id'], $user['id'], $ground, $ownerRating, implode(',', array_unique($tags)), $comment]
);
refresh_venue_rating((int) $b['venue_id']);
db_exec('UPDATE bookings SET updated_at = NOW() WHERE id = ?', [$b['id']]);   // review_id changed → sync it

notify((int) $b['owner_id'], 'new_review', 'New review',
    "{$user['name']} gave {$b['venue_name']} $ground ★.", $id);

ok(['review' => reviews_out([db_one("$reviewSelect WHERE r.id = ?", [$id])])[0]], 201);
