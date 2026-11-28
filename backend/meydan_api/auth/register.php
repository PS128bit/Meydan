<?php
// POST auth/register.php — screen 03 (Sign up)
// Params: name, phone, password, email (optional), role (player|owner, default player)
// 201 → { user, token }
require_once __DIR__ . '/../core.php';
require_method('POST');
require_params(['name', 'phone', 'password']);

$name = param('name');
$phone = normalize_phone(param('phone'));
$email = param('email');
$password = (string) input()['password'];
$role = param('role', 'player');

if (mb_strlen($name) < 2 || mb_strlen($name) > 80) {
    fail('Enter your full name', 400, 'VALIDATION', ['fields' => ['name']]);
}
if ($phone === null) {
    fail('Enter a valid mobile number, e.g. 0300 1234567', 400, 'VALIDATION', ['fields' => ['phone']]);
}
if ($email !== null) {
    $email = normalize_email($email);
    if ($email === null) {
        fail('That email address doesn\'t look right', 400, 'VALIDATION', ['fields' => ['email']]);
    }
}
if (strlen($password) < 8) {
    fail('Password must be at least 8 characters', 400, 'VALIDATION', ['fields' => ['password']]);
}
if (!in_array($role, ['player', 'owner'], true)) {
    fail('role must be player or owner', 400, 'VALIDATION', ['fields' => ['role']]);
}

if (db_value('SELECT id FROM users WHERE phone = ?', [$phone])) {
    fail('This number already has an account. Log in instead.', 409, 'PHONE_TAKEN', ['fields' => ['phone']]);
}
if ($email !== null && db_value('SELECT id FROM users WHERE email = ?', [$email])) {
    fail('This email already has an account.', 409, 'EMAIL_TAKEN', ['fields' => ['email']]);
}

$token = new_token();
$id = db_insert(
    'INSERT INTO users (name, phone, email, password_hash, role, api_token) VALUES (?, ?, ?, ?, ?, ?)',
    [$name, $phone, $email, password_hash($password, PASSWORD_DEFAULT), $role, $token]
);

$user = db_one('SELECT * FROM users WHERE id = ?', [$id]);
ok(['user' => user_out($user), 'token' => $token], 201);
