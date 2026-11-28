<?php
// POST auth/login.php — screen 02 (Log in)
// Params: identifier (phone number OR email), password
// 200 → { user, token, stats }
require_once __DIR__ . '/../core.php';
require_method('POST');
require_params(['identifier', 'password']);

$identifier = param('identifier');
$password = (string) input()['password'];

if (str_contains($identifier, '@')) {
    $user = db_one('SELECT * FROM users WHERE email = ?', [normalize_email($identifier)]);
} else {
    $phone = normalize_phone($identifier);
    $user = $phone ? db_one('SELECT * FROM users WHERE phone = ?', [$phone]) : null;
}

// Same message for "no such user" and "wrong password".
if (!$user || !password_verify($password, $user['password_hash'])) {
    fail('Wrong phone/email or password', 401, 'BAD_LOGIN');
}

// One token per account, reused across logins, so logging in on a
// second phone doesn't sign the first one out.
$token = $user['api_token'];
if (!$token) {
    $token = new_token();
    db_exec('UPDATE users SET api_token = ? WHERE id = ?', [$token, $user['id']]);
}
if (password_needs_rehash($user['password_hash'], PASSWORD_DEFAULT)) {
    db_exec('UPDATE users SET password_hash = ? WHERE id = ?', [password_hash($password, PASSWORD_DEFAULT), $user['id']]);
}

ok(['user' => user_out($user), 'token' => $token, 'stats' => user_stats((int) $user['id'])]);
