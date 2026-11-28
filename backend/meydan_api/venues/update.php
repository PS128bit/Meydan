<?php
// POST venues/update.php — edit a ground, or hide it (is_active=0)
// Params: id + any field from venues/create.php, plus is_active.
// hours / blocked_dates, when sent, replace the whole set.
// → { venue }
require_once __DIR__ . '/../core.php';
require_method('POST');
$owner = require_owner();
require_params(['id']);

$venue = find_own_venue(param_int('id'), $owner);
$fields = venue_input(false);
$hours = hours_input();
$blocked = blocked_dates_input();

$peak = array_key_exists('price_peak', $fields) ? $fields['price_peak'] : $venue['price_peak'];
$ps = array_key_exists('peak_start', $fields) ? $fields['peak_start'] : $venue['peak_start'];
$pe = array_key_exists('peak_end', $fields) ? $fields['peak_end'] : $venue['peak_end'];
if ($peak !== null && ($ps === null || $pe === null)) {
    fail('Set peak_start and peak_end for the peak price', 400, 'VALIDATION', ['fields' => ['peak_start', 'peak_end']]);
}

db()->begin_transaction();
if ($fields) {
    $set = implode(', ', array_map(fn($c) => "$c = ?", array_keys($fields)));
    db_exec("UPDATE venues SET $set, updated_at = NOW() WHERE id = ?", [...array_values($fields), $venue['id']]);
}
save_venue_schedule((int) $venue['id'], $hours, $blocked);
if ($hours !== null || $blocked !== null) {
    touch_venue((int) $venue['id']);
}
db()->commit();

ok(['venue' => venue_out(db_one('SELECT * FROM venues WHERE id = ?', [$venue['id']]))]);
