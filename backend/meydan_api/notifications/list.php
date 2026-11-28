<?php
// GET notifications/list.php — Alerts (screen 15)
// → { notifications: [Notification] (newest 50), unread_count }
require_once __DIR__ . '/../core.php';
$user = require_user();

$rows = db_all('SELECT * FROM notifications WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT 50', [$user['id']]);
ok([
    'notifications' => array_map('notification_out', $rows),
    'unread_count'  => (int) db_value('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$user['id']]),
]);
