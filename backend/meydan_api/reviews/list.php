<?php
// GET reviews/list.php?venue_id=&page= — all reviews of a ground (20 per page)
// → { reviews: [Review], total, page }
require_once __DIR__ . '/../core.php';
$user = require_user();
require_params(['venue_id']);

$venue = find_venue(param_int('venue_id'), $user);
$page = max(1, param_int('page', 1));
$perPage = 20;
$offset = ($page - 1) * $perPage;

$rows = db_all(
    "SELECT r.*, u.name AS player_name, u.avatar_url AS player_avatar_url
       FROM reviews r JOIN users u ON u.id = r.player_id
      WHERE r.venue_id = ? ORDER BY r.created_at DESC
      LIMIT $perPage OFFSET $offset",
    [$venue['id']]
);
ok([
    'reviews' => reviews_out($rows),
    'total'   => (int) db_value('SELECT COUNT(*) FROM reviews WHERE venue_id = ?', [$venue['id']]),
    'page'    => $page,
]);
