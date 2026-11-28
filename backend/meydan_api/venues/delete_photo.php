<?php
// POST venues/delete_photo.php — remove a ground photo
// Params: id   → { venue }
// If it was the cover, the next photo becomes the cover.
require_once __DIR__ . '/../core.php';
require_method('POST');
$owner = require_owner();
require_params(['id']);

$photo = db_one('SELECT * FROM venue_photos WHERE id = ?', [param_int('id')]);
if (!$photo) {
    fail('Photo not found', 404, 'NOT_FOUND');
}
$venue = find_own_venue((int) $photo['venue_id'], $owner);

db_exec('DELETE FROM venue_photos WHERE id = ?', [$photo['id']]);
delete_upload($photo['url']);
refresh_cover((int) $venue['id']);

ok(['venue' => venue_out(db_one('SELECT * FROM venues WHERE id = ?', [$venue['id']]))]);
