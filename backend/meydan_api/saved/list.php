<?php
// GET saved/list.php — Saved grounds (screen 14)
// → { venues: [Venue] }, most recently saved first
require_once __DIR__ . '/../core.php';
$user = require_user();

$rows = db_all(
    'SELECT v.* FROM saved_venues s JOIN venues v ON v.id = s.venue_id
      WHERE s.user_id = ? AND v.is_active = 1
      ORDER BY s.created_at DESC',
    [$user['id']]
);
ok(['venues' => venues_out($rows)]);
