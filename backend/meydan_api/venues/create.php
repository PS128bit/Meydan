<?php
// POST venues/create.php — Add ground, steps 1–3 "Publish" (screens 18–20)
// Params: client_uuid, name, sport, address, price_standard (required);
// description, area, city, latitude, longitude, pitch_size, surface, courts,
// facilities, price_peak, peak_start, peak_end, slot_minutes,
// hours (JSON list), blocked_dates (JSON list)
// 201 → { venue }   (200 with the existing ground if client_uuid was already used)
// Photos are uploaded afterwards with venues/upload_photo.php.
require_once __DIR__ . '/../core.php';
require_method('POST');
$owner = require_owner();
require_params(['client_uuid']);

$uuid = strtolower(param('client_uuid'));
if (!is_uuid($uuid)) {
    fail('client_uuid must be a UUID', 400, 'VALIDATION', ['fields' => ['client_uuid']]);
}

// Retried upload: hand back what was saved the first time.
$existing = db_one('SELECT * FROM venues WHERE client_uuid = ?', [$uuid]);
if ($existing) {
    if ((int) $existing['owner_id'] !== (int) $owner['id']) {
        fail('client_uuid already used', 409, 'DUPLICATE');
    }
    ok(['venue' => venue_out($existing)]);
}

$fields = venue_input(true);
$hours = hours_input();
$blocked = blocked_dates_input();
if (($fields['price_peak'] ?? null) !== null && (empty($fields['peak_start']) || empty($fields['peak_end']))) {
    fail('Set peak_start and peak_end for the peak price', 400, 'VALIDATION', ['fields' => ['peak_start', 'peak_end']]);
}

$fields['client_uuid'] = $uuid;
$fields['owner_id'] = (int) $owner['id'];
$cols = array_keys($fields);

db()->begin_transaction();
$id = db_insert(
    'INSERT INTO venues (' . implode(', ', $cols) . ') VALUES (' . placeholders(count($cols)) . ')',
    array_values($fields)
);
save_venue_schedule($id, $hours, $blocked);
db()->commit();

ok(['venue' => venue_out(db_one('SELECT * FROM venues WHERE id = ?', [$id]))], 201);
