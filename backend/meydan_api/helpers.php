<?php
// Request / response helpers shared by every endpoint.

function config(): array
{
    static $c = null;
    if ($c === null) {
        $c = require __DIR__ . '/config.php';
    }
    return $c;
}

// ---------------------------------------------------------------------
// Responses. Every endpoint answers with the same envelope:
//   success: {"success":true,  "data":{...}, "server_time":"2026-11-28 20:15:03"}
//   failure: {"success":false, "message":"...", "error":"SLOT_TAKEN", "server_time":"..."}
// ---------------------------------------------------------------------

function now_str(): string
{
    return date('Y-m-d H:i:s');
}

function send_json(int $status, array $body): void
{
    $body['server_time'] = now_str();
    $json = json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);

    // Pushes queued by notify() go out after the response, so the app
    // never waits on Firebase. Content-Length + Connection: close let the
    // phone finish reading while PHP carries on.
    $pushes = $body['success'] ? push_queue() : [];
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    if ($pushes) {
        header('Content-Length: ' . strlen($json));
        header('Connection: close');
    }
    echo $json;
    if ($pushes) {
        while (ob_get_level() > 0) {
            ob_end_flush();
        }
        flush();
        if (function_exists('fastcgi_finish_request')) {
            fastcgi_finish_request();
        }
        ignore_user_abort(true);
        foreach ($pushes as $p) {
            try {
                send_push($p['token'], $p['title'], $p['body'], $p['data']);
            } catch (Throwable $e) {
                error_log('Meydan push failed: ' . $e->getMessage());
            }
        }
    }
    exit;
}

/** Pushes waiting to be sent. notify() adds to it; send_json() sends them. */
function push_queue(?array $add = null): array
{
    static $queue = [];
    if ($add !== null) {
        $queue[] = $add;
    }
    return $queue;
}

/** Success. $data is usually an associative array, e.g. ['booking' => …]. */
function ok($data = [], int $status = 200): void
{
    send_json($status, ['success' => true, 'data' => $data]);
}

/**
 * Failure. $error is a short machine-readable code the app can switch on
 * (see API.md, "Error codes"); $message is for showing to the user.
 */
function fail(string $message, int $status = 400, string $error = 'BAD_REQUEST', array $extra = []): void
{
    send_json($status, array_merge(['success' => false, 'message' => $message, 'error' => $error], $extra));
}

// ---------------------------------------------------------------------
// Input. Accepts form fields (Volley StringRequest getParams), query
// string, or a JSON body (JsonObjectRequest) — all merged together.
// ---------------------------------------------------------------------

function input(): array
{
    static $in = null;
    if ($in === null) {
        $in = array_merge($_GET, $_POST);
        $type = $_SERVER['CONTENT_TYPE'] ?? '';
        if (stripos($type, 'application/json') !== false) {
            $json = json_decode(file_get_contents('php://input'), true);
            if (is_array($json)) {
                $in = array_merge($in, $json);
            }
        }
    }
    return $in;
}

/** A trimmed string parameter, or $default when missing/empty. */
function param(string $name, $default = null)
{
    $v = input()[$name] ?? null;
    if (is_string($v)) {
        $v = trim($v);
    }
    return ($v === null || $v === '') ? $default : $v;
}

/** True when the parameter was sent at all (even as an empty string). */
function has_param(string $name): bool
{
    return array_key_exists($name, input());
}

function param_int(string $name, ?int $default = null): ?int
{
    $v = param($name);
    if ($v === null) {
        return $default;
    }
    if (filter_var($v, FILTER_VALIDATE_INT) === false) {
        fail("$name must be a whole number", 400, 'VALIDATION');
    }
    return (int) $v;
}

/** An array parameter: accepts a real JSON array, a JSON string, or "a,b,c". */
function param_list(string $name): ?array
{
    $v = input()[$name] ?? null;
    if ($v === null || $v === '') {
        return null;
    }
    if (is_array($v)) {
        return $v;
    }
    $decoded = json_decode($v, true);
    if (is_array($decoded)) {
        return $decoded;
    }
    return array_values(array_filter(array_map('trim', explode(',', $v)), 'strlen'));
}

/** Stop with 400 if any of these parameters is missing. */
function require_params(array $names): void
{
    $missing = array_values(array_filter($names, fn($n) => param($n) === null));
    if ($missing) {
        fail('Missing: ' . implode(', ', $missing), 400, 'VALIDATION', ['fields' => $missing]);
    }
}

function require_method(string $method): void
{
    if (($_SERVER['REQUEST_METHOD'] ?? 'GET') !== $method) {
        fail("Use $method for this endpoint", 405, 'METHOD_NOT_ALLOWED');
    }
}

// ---------------------------------------------------------------------
// Auth. The app sends the token from login/register in the header
//   X-Auth-Token: <token>
// (Authorization: Bearer <token> and a "token" parameter also work.
//  X-Auth-Token is the safe choice: XAMPP's Apache sometimes drops the
//  Authorization header before PHP sees it.)
// ---------------------------------------------------------------------

function request_token(): ?string
{
    $t = $_SERVER['HTTP_X_AUTH_TOKEN'] ?? null;
    if (!$t) {
        $auth = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
        if (stripos($auth, 'Bearer ') === 0) {
            $t = substr($auth, 7);
        }
    }
    if (!$t) {
        $t = param('token');
    }
    return $t ? trim($t) : null;
}

/** The logged-in user's row, or stop with 401. */
function require_user(): array
{
    $token = request_token();
    if (!$token || !preg_match('/^[a-f0-9]{64}$/', $token)) {
        fail('Please log in again', 401, 'UNAUTHORIZED');
    }
    $user = db_one('SELECT * FROM users WHERE api_token = ?', [$token]);
    if (!$user) {
        fail('Please log in again', 401, 'UNAUTHORIZED');
    }
    return $user;
}

/** Logged-in user who is in owner mode, or stop with 403. */
function require_owner(): array
{
    $user = require_user();
    if ($user['role'] !== 'owner') {
        fail('Switch to owner mode first', 403, 'NOT_OWNER');
    }
    return $user;
}

function new_token(): string
{
    return bin2hex(random_bytes(32));
}

// ---------------------------------------------------------------------
// Validation helpers
// ---------------------------------------------------------------------

/**
 * Pakistani mobile number → 03XXXXXXXXX, or null if it isn't one.
 * Accepts "0300 1234567", "300-1234567", "+92 300 1234567", "923001234567".
 */
function normalize_phone(?string $raw): ?string
{
    if ($raw === null) {
        return null;
    }
    $d = preg_replace('/\D+/', '', $raw);
    if (strlen($d) === 12 && str_starts_with($d, '92')) {
        $d = '0' . substr($d, 2);
    } elseif (strlen($d) === 10 && str_starts_with($d, '3')) {
        $d = '0' . $d;
    }
    return preg_match('/^03\d{9}$/', $d) ? $d : null;
}

function normalize_email(?string $raw): ?string
{
    if ($raw === null || trim($raw) === '') {
        return null;
    }
    $e = strtolower(trim($raw));
    return filter_var($e, FILTER_VALIDATE_EMAIL) ? $e : null;
}

/** "YYYY-MM-DD HH:MM[:SS]" → "YYYY-MM-DD HH:MM:SS", or null. */
function parse_datetime(?string $s): ?string
{
    if ($s === null) {
        return null;
    }
    foreach (['Y-m-d H:i:s', 'Y-m-d H:i'] as $fmt) {
        $d = DateTime::createFromFormat('!' . $fmt, $s);
        if ($d && $d->format($fmt) === $s) {
            return $d->format('Y-m-d H:i:s');
        }
    }
    return null;
}

/** "HH:MM[:SS]" → "HH:MM:SS", or null. */
function parse_time(?string $s): ?string
{
    if ($s === null || !preg_match('/^([01]\d|2[0-3]):([0-5]\d)(:([0-5]\d))?$/', $s, $m)) {
        return null;
    }
    return sprintf('%s:%s:%s', $m[1], $m[2], $m[4] ?? '00');
}

/** "YYYY-MM-DD" → same string if valid, else null. */
function parse_date(?string $s): ?string
{
    if ($s === null) {
        return null;
    }
    $d = DateTime::createFromFormat('!Y-m-d', $s);
    return ($d && $d->format('Y-m-d') === $s) ? $s : null;
}

function is_uuid(?string $s): bool
{
    return $s !== null && (bool) preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $s);
}

function uuid_v4(): string
{
    $b = random_bytes(16);
    $b[6] = chr((ord($b[6]) & 0x0f) | 0x40);
    $b[8] = chr((ord($b[8]) & 0x3f) | 0x80);
    return vsprintf('%s%s-%s-%s-%s-%s%s%s', str_split(bin2hex($b), 4));
}

/** Build "?, ?, ?" for an IN (...) list of $n items. */
function placeholders(int $n): string
{
    return implode(', ', array_fill(0, max($n, 1), '?'));
}

// ---------------------------------------------------------------------
// Images. The app sends a JPEG/PNG/WebP as Base64 (with or without a
// "data:image/jpeg;base64," prefix). Saved as uploads/<folder>/<uuid>.<ext>.
// Returns the relative path stored in the database.
// ---------------------------------------------------------------------

function save_base64_image(string $b64, string $folder): string
{
    if (!in_array($folder, ['venues', 'avatars', 'reviews'], true)) {
        fail('Unknown image folder', 500, 'SERVER');
    }
    if (str_starts_with($b64, 'data:')) {
        $b64 = substr($b64, strpos($b64, ',') + 1);
    }
    // Android's Base64.DEFAULT adds line breaks; URL-safe variant uses -_.
    $b64 = strtr(preg_replace('/\s+/', '', $b64), '-_', '+/');
    $bytes = base64_decode($b64, true);
    if ($bytes === false || $bytes === '') {
        fail('Image is not valid Base64', 400, 'BAD_IMAGE');
    }
    $maxBytes = config()['max_image_mb'] * 1024 * 1024;
    if (strlen($bytes) > $maxBytes) {
        fail('Image is larger than ' . config()['max_image_mb'] . ' MB', 400, 'BAD_IMAGE');
    }
    $info = @getimagesizefromstring($bytes);
    $ext = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/webp' => 'webp'][$info['mime'] ?? ''] ?? null;
    if ($ext === null) {
        fail('Send a JPEG, PNG or WebP image', 400, 'BAD_IMAGE');
    }
    $dir = config()['upload_dir'] . '/' . $folder;
    if (!is_dir($dir)) {
        mkdir($dir, 0775, true);
    }
    $name = uuid_v4() . '.' . $ext;
    file_put_contents("$dir/$name", $bytes);
    return "uploads/$folder/$name";
}

/** Delete a previously saved upload (ignores anything outside uploads/). */
function delete_upload(?string $relPath): void
{
    if ($relPath && preg_match('#^uploads/(venues|avatars|reviews)/[A-Za-z0-9.-]+$#', $relPath)) {
        @unlink(config()['upload_dir'] . '/' . substr($relPath, strlen('uploads/')));
    }
}
