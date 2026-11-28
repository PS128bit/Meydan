<?php
// POST saved/set.php — the heart on a ground (screens 07, 14)
// Params: venue_id, saved (1 = save, 0 = unsave)
// → { venue_id, saved }. Safe to send the same value twice (offline sync).
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['venue_id', 'saved']);

$venueId = param_int('venue_id');
$saved = in_array(strtolower((string) param('saved')), ['1', 'true', 'yes'], true);

if ($saved) {
    find_venue($venueId, $user);   // 404 if the ground doesn't exist
    db_exec('INSERT IGNORE INTO saved_venues (user_id, venue_id) VALUES (?, ?)', [$user['id'], $venueId]);
} else {
    db_exec('DELETE FROM saved_venues WHERE user_id = ? AND venue_id = ?', [$user['id'], $venueId]);
}

ok(['venue_id' => $venueId, 'saved' => $saved]);
