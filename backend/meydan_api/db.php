<?php
// Database connection + small prepared-statement helpers.
// Every query in the API goes through these, so every query is a
// prepared statement (no user input is ever concatenated into SQL).

function db(): mysqli
{
    static $conn = null;
    if ($conn === null) {
        $c = config();
        mysqli_report(MYSQLI_REPORT_ERROR | MYSQLI_REPORT_STRICT);
        $conn = new mysqli($c['db_host'], $c['db_user'], $c['db_pass'], $c['db_name'], $c['db_port']);
        $conn->set_charset('utf8mb4');
        // Keep MySQL's NOW() in the same time zone as PHP.
        $offset = (new DateTime('now', new DateTimeZone($c['timezone'])))->format('P');
        $conn->query("SET time_zone = '$offset'");
    }
    return $conn;
}

/** Run a prepared statement. $params are bound in order to the ? marks. */
function db_run(string $sql, array $params = []): mysqli_stmt
{
    $stmt = db()->prepare($sql);
    $stmt->execute(array_values($params));
    return $stmt;
}

/** All rows as associative arrays. */
function db_all(string $sql, array $params = []): array
{
    $result = db_run($sql, $params)->get_result();
    return $result ? $result->fetch_all(MYSQLI_ASSOC) : [];
}

/** First row, or null. */
function db_one(string $sql, array $params = []): ?array
{
    $rows = db_all($sql, $params);
    return $rows[0] ?? null;
}

/** First column of the first row, or null. */
function db_value(string $sql, array $params = [])
{
    $row = db_one($sql, $params);
    return $row === null ? null : array_values($row)[0];
}

/** INSERT and return the new id. */
function db_insert(string $sql, array $params = []): int
{
    db_run($sql, $params);
    return (int) db()->insert_id;
}

/** UPDATE / DELETE and return the number of rows changed. */
function db_exec(string $sql, array $params = []): int
{
    return db_run($sql, $params)->affected_rows;
}
