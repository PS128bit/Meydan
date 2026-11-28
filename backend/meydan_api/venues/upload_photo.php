<?php
// POST venues/upload_photo.php — Add ground: photos (screen 19)
// Params: venue_id, client_uuid, position (0 = cover), image (Base64 JPEG/PNG/WebP)
// 201 → { photo: {id, client_uuid, url, position}, venue }
// Same client_uuid again → 200 with the photo already saved.
require_once __DIR__ . '/../core.php';
require_method('POST');
$owner = require_owner();
require_params(['venue_id', 'client_uuid', 'image']);

$venue = find_own_venue(param_int('venue_id'), $owner);
$uuid = strtolower(param('client_uuid'));
if (!is_uuid($uuid)) {
    fail('client_uuid must be a UUID', 400, 'VALIDATION', ['fields' => ['client_uuid']]);
}
$photoOut = fn($p) => [
    'id' => (int) $p['id'], 'client_uuid' => $p['client_uuid'],
    'url' => $p['url'], 'position' => (int) $p['position'],
];

$existing = db_one('SELECT * FROM venue_photos WHERE client_uuid = ?', [$uuid]);
if ($existing) {
    ok(['photo' => $photoOut($existing), 'venue' => venue_out(db_one('SELECT * FROM venues WHERE id = ?', [$existing['venue_id']]))]);
}

if ((int) db_value('SELECT COUNT(*) FROM venue_photos WHERE venue_id = ?', [$venue['id']]) >= 12) {
    fail('A ground can have up to 12 photos', 400, 'VALIDATION');
}

$position = param_int('position', (int) db_value('SELECT COALESCE(MAX(position) + 1, 0) FROM venue_photos WHERE venue_id = ?', [$venue['id']]));
$url = save_base64_image((string) input()['image'], 'venues');
$id = db_insert('INSERT INTO venue_photos (client_uuid, venue_id, url, position) VALUES (?, ?, ?, ?)',
    [$uuid, $venue['id'], $url, max(0, $position)]);
refresh_cover((int) $venue['id']);

ok([
    'photo' => $photoOut(db_one('SELECT * FROM venue_photos WHERE id = ?', [$id])),
    'venue' => venue_out(db_one('SELECT * FROM venues WHERE id = ?', [$venue['id']])),
], 201);
