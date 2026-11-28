<?php
// POST auth/save_fcm_token.php — call after login and from onNewToken()
// Params: fcm_token   → { }
// A phone's token belongs to whoever is logged in on it now, so it is
// removed from any other account first (e.g. after switching accounts).
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['fcm_token']);

$token = param('fcm_token');
if (strlen($token) > 255) {
    fail('fcm_token is too long', 400, 'VALIDATION', ['fields' => ['fcm_token']]);
}
db_exec('UPDATE users SET fcm_token = NULL WHERE fcm_token = ? AND id <> ?', [$token, $user['id']]);
db_exec('UPDATE users SET fcm_token = ? WHERE id = ?', [$token, $user['id']]);
ok([]);
