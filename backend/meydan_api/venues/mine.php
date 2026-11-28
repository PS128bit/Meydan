<?php
// GET venues/mine.php — the owner's grounds, including hidden ones (Owner "Grounds" tab)
// → { venues: [Venue + pending_count] }
require_once __DIR__ . '/../core.php';
$owner = require_owner();

$rows = db_all('SELECT * FROM venues WHERE owner_id = ? ORDER BY is_active DESC, created_at DESC', [$owner['id']]);
$pending = [];
foreach (db_all("SELECT venue_id, COUNT(*) n FROM bookings b JOIN venues v ON v.id = b.venue_id
                  WHERE v.owner_id = ? AND b.status = 'pending' AND b.end_at > NOW()
                  GROUP BY venue_id", [$owner['id']]) as $r) {
    $pending[$r['venue_id']] = (int) $r['n'];
}

$venues = venues_out($rows);
foreach ($venues as &$v) {
    $v['pending_count'] = $pending[$v['id']] ?? 0;
}
ok(['venues' => $venues]);
