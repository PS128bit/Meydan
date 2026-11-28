<?php
// Meydan API settings.
// XAMPP defaults: user "root", empty password. To use different values
// without editing this file, create config.local.php next to it that
// returns an array with any of these keys (it is ignored by git).

$config = [
    'db_host' => '127.0.0.1',
    'db_port' => 3306,
    'db_user' => 'root',
    'db_pass' => '',
    'db_name' => 'meydan',

    'timezone' => 'Asia/Karachi',

    // Uploaded images are saved under this folder (inside meydan_api/).
    'upload_dir'    => __DIR__ . '/uploads',
    'max_image_mb'  => 5,

    // Push notifications (FCM HTTP v1). Put the service account JSON from
    // Firebase console → Project settings → Service accounts → "Generate new
    // private key" at this path. Never commit that file.
    // fcm_project_id: leave empty to use the one inside that file.
    'fcm_project_id'      => '',
    'fcm_service_account' => __DIR__ . '/private/firebase-service-account.json',

    // true = show PHP error details in JSON responses. Turn off for the demo.
    'debug' => true,
];

if (is_file(__DIR__ . '/config.local.php')) {
    $config = array_merge($config, require __DIR__ . '/config.local.php');
}

return $config;
