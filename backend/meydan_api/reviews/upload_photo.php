<?php
// POST reviews/upload_photo.php — photos on Rate your game (screen 13)
// Params: review_id, client_uuid, image (Base64)
// 201 → { url }   (200 with the existing url if client_uuid was already used)
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['review_id', 'client_uuid', 'image']);

$uuid = strtolower(param('client_uuid'));
if (!is_uuid($uuid)) {
    fail('client_uuid must be a UUID', 400, 'VALIDATION', ['fields' => ['client_uuid']]);
}
$existing = db_value('SELECT url FROM review_photos WHERE client_uuid = ?', [$uuid]);
if ($existing) {
    ok(['url' => $existing]);
}

$review = db_one('SELECT * FROM reviews WHERE id = ?', [param_int('review_id')]);
if (!$review) {
    fail('Review not found', 404, 'NOT_FOUND');
}
if ((int) $review['player_id'] !== (int) $user['id']) {
    fail('This isn\'t your review', 403, 'FORBIDDEN');
}
$count = (int) db_value('SELECT COUNT(*) FROM review_photos WHERE review_id = ?', [$review['id']]);
if ($count >= 6) {
    fail('A review can have up to 6 photos', 400, 'VALIDATION');
}

$url = save_base64_image((string) input()['image'], 'reviews');
db_insert('INSERT INTO review_photos (client_uuid, review_id, url, position) VALUES (?, ?, ?, ?)',
    [$uuid, $review['id'], $url, $count]);
db_exec('UPDATE reviews SET updated_at = NOW() WHERE id = ?', [$review['id']]);

ok(['url' => $url], 201);
