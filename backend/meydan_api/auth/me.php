<?php
// GET auth/me.php — the logged-in user + Profile stats (screen 16).
// Also a quick way for the app to check its saved token still works.
require_once __DIR__ . '/../core.php';

$user = require_user();
ok(['user' => user_out($user), 'stats' => user_stats((int) $user['id'])]);
