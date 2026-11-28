<?php
// Rules shared by several endpoints: loading things with permission
// checks, opening-hours / clash checks for bookings, and reading the
// ground form (create + update use the same validation).

// ------------------------------ loading ------------------------------

/** A venue row, or 404. Inactive venues are only visible to their owner. */
function find_venue(int $id, ?array $user = null): array
{
    $v = db_one('SELECT * FROM venues WHERE id = ?', [$id]);
    if (!$v || (!$v['is_active'] && (!$user || (int) $v['owner_id'] !== (int) $user['id']))) {
        fail('Ground not found', 404, 'NOT_FOUND');
    }
    return $v;
}

/** A venue the logged-in owner owns, or 404/403. */
function find_own_venue(int $id, array $owner): array
{
    $v = db_one('SELECT * FROM venues WHERE id = ?', [$id]);
    if (!$v) {
        fail('Ground not found', 404, 'NOT_FOUND');
    }
    if ((int) $v['owner_id'] !== (int) $owner['id']) {
        fail('This isn\'t your ground', 403, 'FORBIDDEN');
    }
    return $v;
}

/** A booking row (BOOKING_SELECT) the user may see: its player or the ground's owner. */
function find_booking(int $id, array $user): array
{
    $b = db_one(BOOKING_SELECT . ' WHERE b.id = ?', [$id]);
    if (!$b) {
        fail('Booking not found', 404, 'NOT_FOUND');
    }
    $uid = (int) $user['id'];
    if ((int) $b['player_id'] !== $uid && (int) $b['owner_id'] !== $uid) {
        fail('This isn\'t your booking', 403, 'FORBIDDEN');
    }
    return $b;
}

/** Bump a venue's updated_at so sync/pull sends it again (after photo/hours changes). */
function touch_venue(int $venueId): void
{
    db_exec('UPDATE venues SET updated_at = NOW() WHERE id = ?', [$venueId]);
}

/** cover_photo_url = the photo with the lowest position. */
function refresh_cover(int $venueId): void
{
    $url = db_value('SELECT url FROM venue_photos WHERE venue_id = ? ORDER BY position, id LIMIT 1', [$venueId]);
    db_exec('UPDATE venues SET cover_photo_url = ?, updated_at = NOW() WHERE id = ?', [$url, $venueId]);
}

// ---------------------------- opening hours --------------------------

/**
 * The opening window for a venue on $date (Y-m-d), as
 * ['start' => DateTime, 'end' => DateTime], or null if closed that day
 * (no hours row or a blocked date). Late-night hours end the next day.
 */
function opening_window(array $venue, string $date): ?array
{
    if (db_value('SELECT 1 FROM venue_blocked_dates WHERE venue_id = ? AND blocked_date = ?', [$venue['id'], $date])) {
        return null;
    }
    $dow = (int) (new DateTime($date))->format('N');   // 1 Mon … 7 Sun
    $h = db_one('SELECT open_time, close_time FROM venue_hours WHERE venue_id = ? AND day_of_week = ?', [$venue['id'], $dow]);
    if (!$h) {
        return null;
    }
    $start = new DateTime("$date {$h['open_time']}");
    $end = new DateTime("$date {$h['close_time']}");
    if ($end <= $start) {
        $end->modify('+1 day');   // closes after midnight, or open 24 h when equal
    }
    return ['start' => $start, 'end' => $end];
}

/**
 * Why this slot can't be booked, or null if it's fine. Checks: future,
 * length is a multiple of slot_minutes, court exists, inside opening
 * hours (of that day or, after midnight, of the day before), not blocked.
 */
function slot_problem(array $venue, int $courtNo, string $startAt, string $endAt): ?string
{
    $start = new DateTime($startAt);
    $end = new DateTime($endAt);
    if ($start <= new DateTime()) {
        return 'That time has already passed';
    }
    if ($end <= $start) {
        return 'End time must be after start time';
    }
    $minutes = intdiv($end->getTimestamp() - $start->getTimestamp(), 60);
    $slot = (int) $venue['slot_minutes'];
    if ($minutes % $slot !== 0) {
        return "Book in blocks of $slot minutes";
    }
    if ($minutes > 24 * 60) {
        return 'A booking can be at most 24 hours';
    }
    if ($courtNo < 1 || $courtNo > (int) $venue['courts']) {
        return 'That court doesn\'t exist';
    }
    $day = $start->format('Y-m-d');
    $prevDay = (clone $start)->modify('-1 day')->format('Y-m-d');
    foreach ([$day, $prevDay] as $d) {
        $w = opening_window($venue, $d);
        if ($w && $start >= $w['start'] && $end <= $w['end']) {
            return null;
        }
    }
    return 'The ground is closed at that time';
}

/** An accepted booking on the same court overlaps this slot? Returns its id or null. */
function clashing_booking(int $venueId, int $courtNo, string $startAt, string $endAt, ?int $ignoreId = null): ?int
{
    $id = db_value(
        "SELECT id FROM bookings
          WHERE venue_id = ? AND court_no = ? AND status = 'accepted'
            AND start_at < ? AND end_at > ? AND id <> ?
          LIMIT 1",
        [$venueId, $courtNo, $endAt, $startAt, $ignoreId ?? 0]
    );
    return $id === null ? null : (int) $id;
}

/** "Sun 29 Nov, 8–10 PM" — used in alert texts. */
function slot_label(string $startAt, string $endAt): string
{
    $s = new DateTime($startAt);
    $e = new DateTime($endAt);
    $today = new DateTime('today');
    $diff = (int) $today->diff((clone $s)->setTime(0, 0))->format('%r%a');
    $day = $diff === 0 ? 'today' : ($diff === 1 ? 'tomorrow' : $s->format('D j M'));
    $fmt = fn(DateTime $t) => $t->format('i') === '00' ? $t->format('g') : $t->format('g:i');
    $sameHalf = $s->format('A') === $e->format('A');
    $time = $sameHalf
        ? $fmt($s) . '–' . $fmt($e) . ' ' . $e->format('A')
        : $fmt($s) . ' ' . $s->format('A') . ' – ' . $fmt($e) . ' ' . $e->format('A');
    return "$day, $time";
}

// ----------------------------- ground form ---------------------------

/**
 * Read and validate the ground fields from the request.
 * $creating = true: name, sport, address, price_standard are required.
 * Returns [column => value] for only the fields that were sent.
 */
function venue_input(bool $creating): array
{
    if ($creating) {
        require_params(['name', 'sport', 'address', 'price_standard']);
    }
    $out = [];
    $bad = function (string $field, string $msg) {
        fail($msg, 400, 'VALIDATION', ['fields' => [$field]]);
    };

    foreach (['name' => 100, 'address' => 200, 'area' => 80, 'city' => 60,
              'pitch_size' => 40, 'surface' => 40] as $f => $max) {
        if (has_param($f)) {
            $v = param($f);
            if ($v !== null && mb_strlen($v) > $max) {
                $bad($f, "$f is too long (max $max characters)");
            }
            if ($v === null && in_array($f, ['name', 'address', 'city'], true)) {
                $bad($f, "$f can't be empty");
            }
            $out[$f] = $v;
        }
    }
    if (has_param('description')) {
        $out['description'] = param('description');
    }
    if (has_param('sport')) {
        $s = param('sport');
        if (!in_array($s, SPORTS, true)) {
            $bad('sport', 'sport must be one of: ' . implode(', ', SPORTS));
        }
        $out['sport'] = $s;
    }
    foreach (['latitude' => 90, 'longitude' => 180] as $f => $lim) {
        if (has_param($f)) {
            $v = param($f);
            if ($v !== null && (!is_numeric($v) || abs((float) $v) > $lim)) {
                $bad($f, "$f is not a valid coordinate");
            }
            $out[$f] = $v === null ? null : (float) $v;
        }
    }
    if (has_param('courts')) {
        $c = param_int('courts', 1);
        if ($c < 1 || $c > 20) {
            $bad('courts', 'courts must be between 1 and 20');
        }
        $out['courts'] = $c;
    }
    if (has_param('facilities')) {
        $list = param_list('facilities') ?? [];
        $unknown = array_diff($list, FACILITIES);
        if ($unknown) {
            $bad('facilities', 'Unknown facilities: ' . implode(', ', $unknown));
        }
        $out['facilities'] = implode(',', array_unique($list));
    }
    if (has_param('price_standard')) {
        $p = param_int('price_standard');
        if ($p === null || $p < 1) {
            $bad('price_standard', 'Enter a price per hour');
        }
        $out['price_standard'] = $p;
    }
    if (has_param('price_peak')) {
        $p = param_int('price_peak');
        if ($p !== null && $p < 1) {
            $bad('price_peak', 'Peak price must be more than 0');
        }
        $out['price_peak'] = $p;
    }
    foreach (['peak_start', 'peak_end'] as $f) {
        if (has_param($f)) {
            $raw = param($f);
            $t = parse_time($raw);
            if ($raw !== null && $t === null) {
                $bad($f, "$f must be HH:MM");
            }
            $out[$f] = $t;
        }
    }
    if (has_param('slot_minutes')) {
        $m = param_int('slot_minutes');
        if (!in_array($m, [30, 60, 120], true)) {
            $bad('slot_minutes', 'slot_minutes must be 30, 60 or 120');
        }
        $out['slot_minutes'] = $m;
    }
    if (has_param('is_active')) {
        $out['is_active'] = in_array(strtolower((string) param('is_active', '0')), ['1', 'true', 'yes'], true) ? 1 : 0;
    }
    return $out;
}

/** Validated list of hours from the "hours" parameter, or null if not sent. */
function hours_input(): ?array
{
    if (!has_param('hours')) {
        return null;
    }
    $rows = param_list('hours') ?? [];
    $out = [];
    foreach ($rows as $h) {
        $dow = (int) ($h['day_of_week'] ?? 0);
        $open = parse_time($h['open_time'] ?? null);
        $close = parse_time($h['close_time'] ?? null);
        if ($dow < 1 || $dow > 7 || !$open || !$close) {
            fail('Each hours entry needs day_of_week (1–7), open_time and close_time (HH:MM)', 400, 'VALIDATION', ['fields' => ['hours']]);
        }
        $out[$dow] = [$dow, $open, $close];   // keyed by day, so a repeated day keeps the last one
    }
    return array_values($out);
}

/** Validated list of dates from "blocked_dates", or null if not sent. */
function blocked_dates_input(): ?array
{
    if (!has_param('blocked_dates')) {
        return null;
    }
    $out = [];
    foreach (param_list('blocked_dates') ?? [] as $d) {
        if (!parse_date((string) $d)) {
            fail('blocked_dates must be YYYY-MM-DD dates', 400, 'VALIDATION', ['fields' => ['blocked_dates']]);
        }
        $out[$d] = $d;
    }
    return array_values($out);
}

/** Replace a venue's hours and/or blocked dates (pass null to leave one alone). */
function save_venue_schedule(int $venueId, ?array $hours, ?array $blocked): void
{
    if ($hours !== null) {
        db_exec('DELETE FROM venue_hours WHERE venue_id = ?', [$venueId]);
        foreach ($hours as [$dow, $open, $close]) {
            db_insert('INSERT INTO venue_hours (venue_id, day_of_week, open_time, close_time) VALUES (?, ?, ?, ?)',
                [$venueId, $dow, $open, $close]);
        }
    }
    if ($blocked !== null) {
        db_exec('DELETE FROM venue_blocked_dates WHERE venue_id = ?', [$venueId]);
        foreach ($blocked as $d) {
            db_insert('INSERT INTO venue_blocked_dates (venue_id, blocked_date) VALUES (?, ?)', [$venueId, $d]);
        }
    }
}
