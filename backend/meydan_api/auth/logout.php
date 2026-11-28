<?php
// POST auth/logout.php — Profile → Log out
// Stops pushes to this phone. The app should also clear its saved token.
// → { }
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();

db_exec('UPDATE users SET fcm_token = NULL WHERE id = ?', [$user['id']]);
ok([]);
