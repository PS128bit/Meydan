<?php
// Push notifications through Firebase Cloud Messaging (HTTP v1 API).
//
// Setup (once):
//   1. Firebase console → Project settings → Service accounts →
//      "Generate new private key". Save the file as
//      meydan_api/private/firebase-service-account.json  (never commit it).
//   2. The project id is read from that file. (config.php 'fcm_project_id'
//      overrides it if you ever need to.)
//
// notify() in format.php queues pushes; helpers.php → send_json() calls
// send_push() for each one after the response has gone to the phone.
// If Firebase isn't set up yet, pushes are skipped and the alert is still
// saved for the Alerts screen.

/** Send one push. Returns true if Firebase accepted it. Never throws. */
function send_push(string $fcmToken, string $title, string $body, array $data = []): bool
{
    try {
        $account = fcm_service_account();
        if (!$account) {
            return false;
        }
        $projectId = config()['fcm_project_id'] ?: $account['project_id'];
        $accessToken = fcm_access_token($account);
        if (!$accessToken) {
            return false;
        }

        $message = [
            'message' => [
                'token'        => $fcmToken,
                'notification' => ['title' => $title, 'body' => $body],
                // FCM requires every data value to be a string.
                'data'         => array_map('strval', $data + ['title' => $title, 'body' => $body]),
                'android'      => [
                    'priority'     => 'high',
                    'notification' => ['channel_id' => 'bookings'],
                ],
            ],
        ];
        [$status, $resp] = fcm_http(
            "https://fcm.googleapis.com/v1/projects/$projectId/messages:send",
            json_encode($message),
            ['Content-Type: application/json', "Authorization: Bearer $accessToken"]
        );
        if ($status === 200) {
            return true;
        }

        // The app was uninstalled or the token expired: stop using it.
        $err = json_decode($resp, true);
        $code = $err['error']['details'][0]['errorCode'] ?? ($err['error']['status'] ?? '');
        if (in_array($code, ['UNREGISTERED', 'INVALID_ARGUMENT', 'NOT_FOUND'], true)) {
            db_exec('UPDATE users SET fcm_token = NULL WHERE fcm_token = ?', [$fcmToken]);
        }
        error_log("Meydan FCM send failed ($status): $resp");
        return false;
    } catch (Throwable $e) {
        error_log('Meydan FCM error: ' . $e->getMessage());
        return false;
    }
}

/** The service account JSON as an array, or null if it isn't there yet. */
function fcm_service_account(): ?array
{
    static $account = false;
    if ($account === false) {
        $path = config()['fcm_service_account'];
        $json = is_file($path) ? json_decode(file_get_contents($path), true) : null;
        $account = (is_array($json) && isset($json['client_email'], $json['private_key'], $json['project_id'])) ? $json : null;
        if ($account === null) {
            error_log('Meydan FCM: no service account at ' . $path . ' — pushes are off');
        }
    }
    return $account;
}

/**
 * OAuth access token for FCM. Google tokens last an hour; we cache it in
 * private/ for 50 minutes so each push doesn't need a new one.
 */
function fcm_access_token(array $account): ?string
{
    $cache = dirname(config()['fcm_service_account']) . '/fcm-token-cache.json';
    $cached = is_file($cache) ? json_decode(file_get_contents($cache), true) : null;
    if ($cached && ($cached['expires'] ?? 0) > time() + 60 && ($cached['client'] ?? '') === $account['client_email']) {
        return $cached['token'];
    }

    $jwt = fcm_jwt($account);
    if (!$jwt) {
        return null;
    }
    [$status, $resp] = fcm_http(
        'https://oauth2.googleapis.com/token',
        http_build_query(['grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion' => $jwt]),
        ['Content-Type: application/x-www-form-urlencoded']
    );
    $json = json_decode($resp, true);
    if ($status !== 200 || empty($json['access_token'])) {
        error_log("Meydan FCM: couldn't get access token ($status): $resp");
        return null;
    }
    @file_put_contents($cache, json_encode([
        'token' => $json['access_token'], 'expires' => time() + 3000, 'client' => $account['client_email'],
    ]));
    return $json['access_token'];
}

/** A signed JWT (RS256) asking Google for permission to send FCM messages. */
function fcm_jwt(array $account): ?string
{
    $b64url = fn(string $s) => rtrim(strtr(base64_encode($s), '+/', '-_'), '=');
    $now = time();
    $header = $b64url(json_encode(['alg' => 'RS256', 'typ' => 'JWT']));
    $claims = $b64url(json_encode([
        'iss'   => $account['client_email'],
        'scope' => 'https://www.googleapis.com/auth/firebase.messaging',
        'aud'   => 'https://oauth2.googleapis.com/token',
        'iat'   => $now,
        'exp'   => $now + 3600,
    ]));
    $key = openssl_pkey_get_private($account['private_key']);
    if (!$key || !openssl_sign("$header.$claims", $signature, $key, OPENSSL_ALGO_SHA256)) {
        error_log('Meydan FCM: could not sign JWT — is the private key in the service account file intact?');
        return null;
    }
    return "$header.$claims." . $b64url($signature);
}

/** POST with cURL. Returns [http status, body]. */
function fcm_http(string $url, string $body, array $headers): array
{
    $ch = curl_init($url);
    curl_setopt_array($ch, [
        CURLOPT_POST           => true,
        CURLOPT_POSTFIELDS     => $body,
        CURLOPT_HTTPHEADER     => $headers,
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_CONNECTTIMEOUT => 5,
        CURLOPT_TIMEOUT        => 10,
    ]);
    $resp = curl_exec($ch);
    $status = (int) curl_getinfo($ch, CURLINFO_HTTP_CODE);
    if ($resp === false) {
        $resp = 'cURL error: ' . curl_error($ch);
    }
    curl_close($ch);
    return [$status, (string) $resp];
}
