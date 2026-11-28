<?php
// Every endpoint starts with:   require_once __DIR__ . '/../core.php';
// (or '/core.php' for files in this folder). It loads settings, the
// database helpers, request/response helpers and the JSON formatters,
// and turns any uncaught error into a JSON 500 instead of an HTML page.

require_once __DIR__ . '/helpers.php';
require_once __DIR__ . '/db.php';
require_once __DIR__ . '/format.php';
require_once __DIR__ . '/logic.php';
if (is_file(__DIR__ . '/fcm.php')) {
    require_once __DIR__ . '/fcm.php';
}

date_default_timezone_set(config()['timezone']);
ini_set('display_errors', '0');

// Let the app call the API from anywhere (also handy for testing in a browser).
header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Content-Type, X-Auth-Token, Authorization');
if (($_SERVER['REQUEST_METHOD'] ?? '') === 'OPTIONS') {
    http_response_code(204);
    exit;
}

set_exception_handler(function (Throwable $e) {
    $extra = config()['debug']
        ? ['detail' => $e->getMessage(), 'where' => basename($e->getFile()) . ':' . $e->getLine()]
        : [];
    fail('Something went wrong on the server', 500, 'SERVER', $extra);
});

set_error_handler(function ($severity, $message, $file, $line) {
    if (!(error_reporting() & $severity)) {
        return false;   // silenced with @
    }
    throw new ErrorException($message, 0, $severity, $file, $line);
});
