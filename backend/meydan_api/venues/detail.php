<?php
// GET venues/detail.php?id= — Ground details (screen 07)
// → { venue, owner: {id, name, avatar_url}, reviews: [Review] (newest 10), is_saved }
require_once __DIR__ . '/../core.php';
$user = require_user();
require_params(['id']);

$venue = find_venue(param_int('id'), $user);

$owner = db_one('SELECT id, name, avatar_url FROM users WHERE id = ?', [$venue['owner_id']]);
$reviews = db_all(
    'SELECT r.*, u.name AS player_name, u.avatar_url AS player_avatar_url
       FROM reviews r JOIN users u ON u.id = r.player_id
      WHERE r.venue_id = ? ORDER BY r.created_at DESC LIMIT 10',
    [$venue['id']]
);
$saved = (bool) db_value('SELECT 1 FROM saved_venues WHERE user_id = ? AND venue_id = ?', [$user['id'], $venue['id']]);

ok([
    'venue'    => venue_out($venue),
    'owner'    => ['id' => (int) $owner['id'], 'name' => $owner['name'], 'avatar_url' => $owner['avatar_url']],
    'reviews'  => reviews_out($reviews),
    'is_saved' => $saved,
]);
