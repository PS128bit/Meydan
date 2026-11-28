<?php
// POST notifications/mark_read.php — tap an alert, or "Mark all read" (screen 15)
// Params: id, or all=1   → { unread_count }
require_once __DIR__ . '/../core.php';
require_method('POST');
$user = require_user();

if (param('all') === '1') {
    db_exec('UPDATE notifications SET is_read = 1 WHERE user_id = ? AND is_read = 0', [$user['id']]);
} else {
    require_params(['id']);
    db_exec('UPDATE notifications SET is_read = 1 WHERE id = ? AND user_id = ?', [param_int('id'), $user['id']]);
}

ok(['unread_count' => (int) db_value('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$user['id']])]);
