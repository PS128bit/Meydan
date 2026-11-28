<?php
// POST auth/update_profile.php — Profile (screen 16), "Own a ground?" switch
// Params (any of): name, email ("" removes it), phone, role (player|owner), avatar (Base64)
// → { user }
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();
$set = [];

if (has_param('name')) {
    $name = param('name');
    if ($name === null || mb_strlen($name) < 2 || mb_strlen($name) > 80) {
        fail('Enter your full name', 400, 'VALIDATION', ['fields' => ['name']]);
    }
    $set['name'] = $name;
}
if (has_param('email')) {
    $raw = param('email');
    $email = $raw === null ? null : normalize_email($raw);
    if ($raw !== null && $email === null) {
        fail('That email address doesn\'t look right', 400, 'VALIDATION', ['fields' => ['email']]);
    }
    if ($email !== null && db_value('SELECT id FROM users WHERE email = ? AND id <> ?', [$email, $user['id']])) {
        fail('This email already has an account.', 409, 'EMAIL_TAKEN', ['fields' => ['email']]);
    }
    $set['email'] = $email;
}
if (has_param('phone')) {
    $phone = normalize_phone(param('phone'));
    if ($phone === null) {
        fail('Enter a valid mobile number, e.g. 0300 1234567', 400, 'VALIDATION', ['fields' => ['phone']]);
    }
    if (db_value('SELECT id FROM users WHERE phone = ? AND id <> ?', [$phone, $user['id']])) {
        fail('This number already has an account.', 409, 'PHONE_TAKEN', ['fields' => ['phone']]);
    }
    $set['phone'] = $phone;
}
if (has_param('role')) {
    $role = param('role');
    if (!in_array($role, ['player', 'owner'], true)) {
        fail('role must be player or owner', 400, 'VALIDATION', ['fields' => ['role']]);
    }
    $set['role'] = $role;
}
$oldAvatar = null;
if (param('avatar') !== null) {
    $set['avatar_url'] = save_base64_image((string) input()['avatar'], 'avatars');
    $oldAvatar = $user['avatar_url'];
}

if ($set) {
    $cols = implode(', ', array_map(fn($c) => "$c = ?", array_keys($set)));
    db_exec("UPDATE users SET $cols WHERE id = ?", [...array_values($set), $user['id']]);
    delete_upload($oldAvatar);
}

ok(['user' => user_out(db_one('SELECT * FROM users WHERE id = ?', [$user['id']]))]);
