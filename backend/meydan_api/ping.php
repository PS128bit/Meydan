<?php
// GET ping.php — no login needed. The app calls this to check that
// BASE_URL is right and the database is reachable.
require_once __DIR__ . '/core.php';

ok([
    'status'   => 'ok',
    'database' => (int) db_value('SELECT COUNT(*) FROM venues') >= 0 ? 'connected' : 'error',
    'version'  => 1,
]);
