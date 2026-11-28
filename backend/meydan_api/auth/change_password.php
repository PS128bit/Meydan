<?php
// POST auth/change_password.php — Profile → Change password
// Params: current_password, new_password (≥ 8)   → { }
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
require_params(['current_password', 'new_password']);

if (!password_verify((string) input()['current_password'], $user['password_hash'])) {
    fail('Current password is wrong', 401, 'BAD_LOGIN', ['fields' => ['current_password']]);
}
$new = (string) input()['new_password'];
if (strlen($new) < 8) {
    fail('Password must be at least 8 characters', 400, 'VALIDATION', ['fields' => ['new_password']]);
}

db_exec('UPDATE users SET password_hash = ? WHERE id = ?', [password_hash($new, PASSWORD_DEFAULT), $user['id']]);
ok([]);
