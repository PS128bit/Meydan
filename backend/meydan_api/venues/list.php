<?php
// GET venues/list.php — Home, Search results, Filters (screens 04–06)
// All params optional: q, sport, city, min_price, max_price, facilities,
// time_band, lat, lng, max_km, sort, page, per_page, since
// → { venues: [Venue], total, page, per_page }
require_once __DIR__ . '/../core.php';
require_user();

$where = [];
$params = [];

// since = sync mode: everything changed, including hidden grounds.
$since = param('since');
if ($since !== null) {
    $since = parse_datetime($since) ?? fail('since must be YYYY-MM-DD HH:MM:SS', 400, 'VALIDATION');
    $where[] = 'v.updated_at > ?';
    $params[] = $since;
} else {
    $where[] = 'v.is_active = 1';
}

// Free-text search over name, area, address, city and sport
// ("table tennis" finds table_tennis, "halls" finds event_hall).
$q = param('q');
if ($q !== null) {
    $terms = array_unique([$q, rtrim($q, 'sS')]);
    $or = [];
    foreach ($terms as $t) {
        $like = '%' . addcslashes($t, '%_\\') . '%';
        $or[] = "(v.name LIKE ? OR v.area LIKE ? OR v.address LIKE ? OR v.city LIKE ? OR REPLACE(v.sport, '_', ' ') LIKE ?)";
        array_push($params, $like, $like, $like, $like, $like);
    }
    $where[] = '(' . implode(' OR ', $or) . ')';
}

$sport = param('sport');
if ($sport !== null) {
    if (!in_array($sport, SPORTS, true)) {
        fail('Unknown sport', 400, 'VALIDATION', ['fields' => ['sport']]);
    }
    $where[] = 'v.sport = ?';
    $params[] = $sport;
}

$city = param('city');
if ($city !== null) {
    $where[] = 'v.city = ?';
    $params[] = $city;
}

$minPrice = param_int('min_price');
if ($minPrice !== null) {
    $where[] = 'v.price_standard >= ?';
    $params[] = $minPrice;
}
$maxPrice = param_int('max_price');
if ($maxPrice !== null) {
    $where[] = 'v.price_standard <= ?';
    $params[] = $maxPrice;
}

foreach (param_list('facilities') ?? [] as $f) {
    if (!in_array($f, FACILITIES, true)) {
        fail("Unknown facility: $f", 400, 'VALIDATION', ['fields' => ['facilities']]);
    }
    $where[] = 'FIND_IN_SET(?, v.facilities) > 0';
    $params[] = $f;
}

// Distance from the player, when the app sends its location.
$lat = param('lat');
$lng = param('lng');
$distanceSql = 'NULL';
$distanceParams = [];
if ($lat !== null && $lng !== null) {
    if (!is_numeric($lat) || !is_numeric($lng)) {
        fail('lat and lng must be numbers', 400, 'VALIDATION');
    }
    $distanceSql = 'CASE WHEN v.latitude IS NULL THEN NULL ELSE 6371 * ACOS(LEAST(1,
        COS(RADIANS(?)) * COS(RADIANS(v.latitude)) * COS(RADIANS(v.longitude) - RADIANS(?))
        + SIN(RADIANS(?)) * SIN(RADIANS(v.latitude)))) END';
    $distanceParams = [(float) $lat, (float) $lng, (float) $lat];
}

$sort = param('sort', 'rating');
$orderBy = [
    'rating'     => 'v.rating_avg DESC, v.rating_count DESC, v.name',
    'price_asc'  => 'v.price_standard ASC, v.name',
    'price_desc' => 'v.price_standard DESC, v.name',
    'newest'     => 'v.created_at DESC',
    'distance'   => 'distance_km IS NULL, distance_km ASC',
][$sort] ?? fail('sort must be rating, price_asc, price_desc, newest or distance', 400, 'VALIDATION');
if ($sort === 'distance' && !$distanceParams) {
    fail('Send lat and lng to sort by distance', 400, 'VALIDATION');
}

$rows = db_all(
    "SELECT v.*, $distanceSql AS distance_km FROM venues v
      WHERE " . implode(' AND ', $where) . "
      ORDER BY $orderBy",
    array_merge($distanceParams, $params)
);

// Filters that are easier in PHP than in SQL.
$maxKm = param('max_km');
if ($maxKm !== null && $distanceParams) {
    $rows = array_filter($rows, fn($v) => $v['distance_km'] !== null && $v['distance_km'] <= (float) $maxKm);
}

$band = param('time_band');
if ($band !== null) {
    $bands = [
        'morning'   => [[360, 720]],              // 6 AM – 12 PM
        'afternoon' => [[720, 1020]],             // 12 PM – 5 PM
        'evening'   => [[1020, 1260]],            // 5 PM – 9 PM
        'night'     => [[1260, 1440], [0, 180]],  // 9 PM – 3 AM
    ];
    $want = $bands[$band] ?? fail('time_band must be morning, afternoon, evening or night', 400, 'VALIDATION');
    $hours = [];
    if ($rows) {
        $ids = array_map(fn($v) => (int) $v['id'], $rows);
        foreach (db_all('SELECT venue_id, open_time, close_time FROM venue_hours WHERE venue_id IN (' . placeholders(count($ids)) . ')', $ids) as $h) {
            $hours[$h['venue_id']][] = $h;
        }
    }
    $mins = fn(string $t) => (int) substr($t, 0, 2) * 60 + (int) substr($t, 3, 2);
    $rows = array_filter($rows, function ($v) use ($hours, $want, $mins) {
        foreach ($hours[$v['id']] ?? [] as $h) {
            $o = $mins($h['open_time']);
            $c = $mins($h['close_time']);
            $open = $c > $o ? [[$o, $c]] : ($c === $o ? [[0, 1440]] : [[$o, 1440], [0, $c]]);
            foreach ($open as [$a, $b]) {
                foreach ($want as [$x, $y]) {
                    if ($a < $y && $b > $x) {
                        return true;
                    }
                }
            }
        }
        return false;
    });
}

$rows = array_values($rows);
$page = max(1, param_int('page', 1));
$perPage = min(100, max(1, param_int('per_page', 50)));

ok([
    'venues'   => venues_out(array_slice($rows, ($page - 1) * $perPage, $perPage)),
    'total'    => count($rows),
    'page'     => $page,
    'per_page' => $perPage,
]);
