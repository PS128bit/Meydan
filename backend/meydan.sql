-- =====================================================================
--  Meydan — MySQL / MariaDB schema + demo data
--  Team Supernova · Software for Mobile Devices · Fall 2026
--
--  Import in phpMyAdmin (Import tab → choose this file → Go), or:
--      mysql -u root < meydan.sql
--  Re-importing is safe: it drops and recreates every table.
--
--  Conventions
--    * Every table has updated_at (auto-updated). The app's sync asks
--      for rows changed "since" its last sync time.
--    * Rows the phone can create offline carry client_uuid (unique).
--      A retried upload with the same UUID returns the existing row
--      instead of creating a duplicate.
--    * Times are Asia/Karachi local time. Datetimes: 'YYYY-MM-DD HH:MM:SS'.
--    * Days of week are ISO: 1 = Monday … 7 = Sunday.
--    * Image columns hold a path relative to the API folder,
--      e.g. 'uploads/venues/ab12.jpg'. The app prefixes BASE_URL.
--    * Demo accounts all use the password: password123
-- =====================================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS meydan
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE meydan;

SET FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS notifications;
DROP TABLE IF EXISTS saved_venues;
DROP TABLE IF EXISTS review_photos;
DROP TABLE IF EXISTS reviews;
DROP TABLE IF EXISTS bookings;
DROP TABLE IF EXISTS venue_blocked_dates;
DROP TABLE IF EXISTS venue_hours;
DROP TABLE IF EXISTS venue_photos;
DROP TABLE IF EXISTS venues;
DROP TABLE IF EXISTS users;
SET FOREIGN_KEY_CHECKS = 1;

-- ---------------------------------------------------------------------
-- users — players and ground owners (screens 02, 03, 16)
-- phone is stored normalised as 03XXXXXXXXX. email is optional.
-- role is the mode the account signed up for; Profile → "Own a ground?"
-- switches it to 'owner'.
-- ---------------------------------------------------------------------
CREATE TABLE users (
  id              INT UNSIGNED NOT NULL AUTO_INCREMENT,
  name            VARCHAR(80)  NOT NULL,
  phone           VARCHAR(15)  NOT NULL,
  email           VARCHAR(120) NULL,
  password_hash   VARCHAR(255) NOT NULL,
  role            ENUM('player','owner') NOT NULL DEFAULT 'player',
  avatar_url      VARCHAR(255) NULL,
  fcm_token       VARCHAR(255) NULL,
  api_token       CHAR(64)     NULL,
  created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_users_phone (phone),
  UNIQUE KEY uq_users_email (email),
  UNIQUE KEY uq_users_token (api_token)
) ENGINE=InnoDB;

-- ---------------------------------------------------------------------
-- venues — a ground / court / hall listed by an owner (07, 18–20)
-- facilities: comma list of parking, floodlights, changing_rooms,
--             water, indoor, washrooms, cafe
-- Peak pricing applies between peak_start and peak_end when set.
-- cover_photo_url is a copy of the first photo, so lists need no join.
-- rating_avg / rating_count are recalculated when a review is posted.
-- ---------------------------------------------------------------------
CREATE TABLE venues (
  id               INT UNSIGNED NOT NULL AUTO_INCREMENT,
  client_uuid      CHAR(36)     NULL,
  owner_id         INT UNSIGNED NOT NULL,
  name             VARCHAR(100) NOT NULL,
  sport            ENUM('futsal','cricket','padel','squash','table_tennis',
                        'swimming','event_hall','workshop') NOT NULL,
  description      TEXT         NULL,
  address          VARCHAR(200) NOT NULL,
  area             VARCHAR(80)  NULL,
  city             VARCHAR(60)  NOT NULL DEFAULT 'Islamabad',
  latitude         DECIMAL(9,6) NULL,
  longitude        DECIMAL(9,6) NULL,
  pitch_size       VARCHAR(40)  NULL,
  surface          VARCHAR(40)  NULL,
  courts           TINYINT UNSIGNED NOT NULL DEFAULT 1,
  facilities       VARCHAR(255) NOT NULL DEFAULT '',
  price_standard   INT UNSIGNED NOT NULL,
  price_peak       INT UNSIGNED NULL,
  peak_start       TIME         NULL,
  peak_end         TIME         NULL,
  slot_minutes     SMALLINT UNSIGNED NOT NULL DEFAULT 60,
  cover_photo_url  VARCHAR(255) NULL,
  rating_avg       DECIMAL(2,1) NOT NULL DEFAULT 0.0,
  rating_count     INT UNSIGNED NOT NULL DEFAULT 0,
  is_active        TINYINT(1)   NOT NULL DEFAULT 1,
  created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_venues_uuid (client_uuid),
  KEY ix_venues_search (is_active, sport, city),
  KEY ix_venues_owner (owner_id),
  KEY ix_venues_updated (updated_at),
  CONSTRAINT fk_venues_owner FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Photos of a ground (19). position 0 is the cover.
CREATE TABLE venue_photos (
  id           INT UNSIGNED NOT NULL AUTO_INCREMENT,
  client_uuid  CHAR(36)     NULL,
  venue_id     INT UNSIGNED NOT NULL,
  url          VARCHAR(255) NOT NULL,
  position     TINYINT UNSIGNED NOT NULL DEFAULT 0,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_photos_uuid (client_uuid),
  KEY ix_photos_venue (venue_id, position),
  CONSTRAINT fk_photos_venue FOREIGN KEY (venue_id) REFERENCES venues(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Opening hours (07 day bar, 20). One row per open day; a missing day is closed.
-- close_time earlier than open_time means it closes after midnight.
-- open_time = close_time means open 24 hours.
CREATE TABLE venue_hours (
  id           INT UNSIGNED NOT NULL AUTO_INCREMENT,
  venue_id     INT UNSIGNED NOT NULL,
  day_of_week  TINYINT UNSIGNED NOT NULL,          -- 1 Mon … 7 Sun
  open_time    TIME NOT NULL,
  close_time   TIME NOT NULL,
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_hours_day (venue_id, day_of_week),
  CONSTRAINT fk_hours_venue FOREIGN KEY (venue_id) REFERENCES venues(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Dates the owner has closed the ground (20, "Blocked dates").
CREATE TABLE venue_blocked_dates (
  id            INT UNSIGNED NOT NULL AUTO_INCREMENT,
  venue_id      INT UNSIGNED NOT NULL,
  blocked_date  DATE NOT NULL,
  updated_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_blocked (venue_id, blocked_date),
  CONSTRAINT fk_blocked_venue FOREIGN KEY (venue_id) REFERENCES venues(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ---------------------------------------------------------------------
-- bookings — a player's request for a slot (08–12, 17, 21–23)
-- start_at / end_at are full datetimes so late-night slots that cross
-- midnight work. Two bookings clash when they share venue + court and
--   existing.start_at < new.end_at AND existing.end_at > new.start_at
-- among bookings that are 'pending' or 'accepted'.
-- "Past" in the app = accepted AND end_at < NOW(); no extra status needed.
-- ---------------------------------------------------------------------
CREATE TABLE bookings (
  id             INT UNSIGNED NOT NULL AUTO_INCREMENT,
  client_uuid    CHAR(36)     NOT NULL,
  venue_id       INT UNSIGNED NOT NULL,
  player_id      INT UNSIGNED NOT NULL,
  court_no       TINYINT UNSIGNED NOT NULL DEFAULT 1,
  start_at       DATETIME     NOT NULL,
  end_at         DATETIME     NOT NULL,
  players        SMALLINT UNSIGNED NOT NULL DEFAULT 10,
  note           VARCHAR(300) NULL,
  total_price    INT UNSIGNED NOT NULL,
  status         ENUM('pending','accepted','declined','cancelled') NOT NULL DEFAULT 'pending',
  decline_reason VARCHAR(200) NULL,
  responded_at   DATETIME     NULL,                 -- when the owner accepted/declined
  cancelled_at   DATETIME     NULL,
  created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_bookings_uuid (client_uuid),
  KEY ix_bookings_slot (venue_id, court_no, start_at, end_at, status),
  KEY ix_bookings_player (player_id, start_at),
  KEY ix_bookings_updated (updated_at),
  CONSTRAINT fk_bookings_venue  FOREIGN KEY (venue_id)  REFERENCES venues(id) ON DELETE CASCADE,
  CONSTRAINT fk_bookings_player FOREIGN KEY (player_id) REFERENCES users(id)  ON DELETE CASCADE
) ENGINE=InnoDB;

-- ---------------------------------------------------------------------
-- reviews — "Rate your game" (13), shown on Ground details (07)
-- One review per booking. tags: comma list of good_turf, bright_lights,
-- clean, easy_parking, overpriced, quick_replies, friendly, on_time
-- ---------------------------------------------------------------------
CREATE TABLE reviews (
  id             INT UNSIGNED NOT NULL AUTO_INCREMENT,
  client_uuid    CHAR(36)     NOT NULL,
  booking_id     INT UNSIGNED NOT NULL,
  venue_id       INT UNSIGNED NOT NULL,
  player_id      INT UNSIGNED NOT NULL,
  ground_rating  TINYINT UNSIGNED NOT NULL,         -- 1–5
  owner_rating   TINYINT UNSIGNED NOT NULL,         -- 1–5
  tags           VARCHAR(255) NOT NULL DEFAULT '',
  comment        TEXT         NULL,
  created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_reviews_uuid (client_uuid),
  UNIQUE KEY uq_reviews_booking (booking_id),
  KEY ix_reviews_venue (venue_id, created_at),
  CONSTRAINT fk_reviews_booking FOREIGN KEY (booking_id) REFERENCES bookings(id) ON DELETE CASCADE,
  CONSTRAINT fk_reviews_venue   FOREIGN KEY (venue_id)   REFERENCES venues(id)   ON DELETE CASCADE,
  CONSTRAINT fk_reviews_player  FOREIGN KEY (player_id)  REFERENCES users(id)    ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE review_photos (
  id           INT UNSIGNED NOT NULL AUTO_INCREMENT,
  client_uuid  CHAR(36)     NULL,
  review_id    INT UNSIGNED NOT NULL,
  url          VARCHAR(255) NOT NULL,
  position     TINYINT UNSIGNED NOT NULL DEFAULT 0,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_rphotos_uuid (client_uuid),
  KEY ix_rphotos_review (review_id),
  CONSTRAINT fk_rphotos_review FOREIGN KEY (review_id) REFERENCES reviews(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Saved grounds (14). The heart on a ground card.
CREATE TABLE saved_venues (
  user_id     INT UNSIGNED NOT NULL,
  venue_id    INT UNSIGNED NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, venue_id),
  CONSTRAINT fk_saved_user  FOREIGN KEY (user_id)  REFERENCES users(id)  ON DELETE CASCADE,
  CONSTRAINT fk_saved_venue FOREIGN KEY (venue_id) REFERENCES venues(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ---------------------------------------------------------------------
-- notifications — Alerts screen (15). Every push is also stored here,
-- so the list works offline and survives a missed push.
-- ref_id points at the booking (or review) the alert is about.
-- ---------------------------------------------------------------------
CREATE TABLE notifications (
  id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id     INT UNSIGNED NOT NULL,
  type        ENUM('booking_request','booking_accepted','booking_declined',
                   'booking_cancelled','new_review','system') NOT NULL,
  title       VARCHAR(100) NOT NULL,
  body        VARCHAR(255) NOT NULL,
  ref_id      INT UNSIGNED NULL,
  is_read     TINYINT(1)   NOT NULL DEFAULT 0,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY ix_notif_user (user_id, created_at),
  KEY ix_notif_updated (updated_at),
  CONSTRAINT fk_notif_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;


-- =====================================================================
--  Demo data. Booking dates are relative to the day you import, so the
--  app always has an upcoming match, a pending request and a past game.
--  Password for every account: password123
-- =====================================================================

SET @pw = '$2y$10$f1LC.ZwD9CfY6YkIcDLNaeLhkBxCoyTmyUQjibodGJqe0DscZ32jS';

INSERT INTO users (id, name, phone, email, password_hash, role) VALUES
  (1, 'Bilal Ahmed',   '03001111111', 'bilal@meydan.pk',  @pw, 'owner'),
  (2, 'Sana Malik',    '03002222222', NULL,               @pw, 'owner'),
  (3, 'Hamza Khan',    '03003333333', 'hamza@meydan.pk',  @pw, 'player'),
  (4, 'Ayesha Raza',   '03004444444', NULL,               @pw, 'player'),
  (5, 'Usman Tariq',   '03005555555', 'usman@meydan.pk',  @pw, 'player');

INSERT INTO venues (id, owner_id, name, sport, description, address, area, city,
                    latitude, longitude, pitch_size, surface, courts, facilities,
                    price_standard, price_peak, peak_start, peak_end, slot_minutes,
                    rating_avg, rating_count) VALUES
  (1, 1, 'Kickoff Futsal Arena', 'futsal',
      'Indoor 5-a-side court with artificial turf and floodlights. Open late.',
      'F-11 Markaz, Islamabad', 'F-11', 'Islamabad', 33.684400, 72.988900,
      '5-a-side', 'Artificial turf', 3, 'parking,floodlights,changing_rooms,water,indoor',
      3000, 3800, '18:00:00', '23:00:00', 60, 4.5, 2),
  (2, 1, 'Margalla Cricket Ground', 'cricket',
      'Full-size turf wicket with practice nets. Day and night matches.',
      'Sector E-7, near Margalla Road', 'E-7', 'Islamabad', 33.729400, 73.059900,
      'Full ground', 'Natural grass', 1, 'parking,floodlights,changing_rooms,water,washrooms',
      6000, 8000, '18:00:00', '23:00:00', 60, 5.0, 1),
  (3, 2, 'Smash Padel Club', 'padel',
      'Two glass-walled panoramic padel courts. Rackets available on request.',
      'Street 12, E-11/3', 'E-11', 'Islamabad', 33.698000, 72.974500,
      'Doubles', 'Synthetic grass', 2, 'parking,floodlights,water,washrooms,cafe',
      4000, 5000, '17:00:00', '23:00:00', 60, 0.0, 0),
  (4, 2, 'Blue Area Squash Courts', 'squash',
      'Air-conditioned glass-back squash courts in the heart of Blue Area.',
      'Jinnah Avenue, Blue Area', 'Blue Area', 'Islamabad', 33.716000, 73.071000,
      'Standard', 'Maple wood', 2, 'changing_rooms,water,indoor,washrooms',
      1500, NULL, NULL, NULL, 60, 0.0, 0),
  (5, 1, 'Spin Table Tennis Hub', 'table_tennis',
      'Six tournament tables with good lighting. Paddles and balls included.',
      'G-9 Markaz', 'G-9', 'Islamabad', 33.693000, 73.031000,
      'Tournament table', 'Rubber floor', 6, 'water,indoor,washrooms',
      800, NULL, NULL, NULL, 60, 0.0, 0),
  (6, 2, 'Aqua Swim Centre', 'swimming',
      '25 m heated indoor pool with lanes for laps and a shallow end.',
      'I-8 Markaz', 'I-8', 'Islamabad', 33.667000, 73.075000,
      '25 m, 6 lanes', 'Heated pool', 1, 'parking,changing_rooms,indoor,washrooms',
      2500, NULL, NULL, NULL, 60, 0.0, 0),
  (7, 1, 'Grand Courtyard Hall', 'event_hall',
      'Indoor hall for concerts, birthdays and corporate events. Seats 300.',
      'F-7 Markaz, Jinnah Super', 'F-7', 'Islamabad', 33.720000, 73.056000,
      '300 guests', 'Marble', 1, 'parking,water,indoor,washrooms,cafe',
      15000, 20000, '18:00:00', '23:00:00', 120, 0.0, 0),
  (8, 2, 'Studio Nine Workshop Space', 'workshop',
      'Bright studio with projector and whiteboards for workshops and classes.',
      'Saddar, Rawalpindi', 'Saddar', 'Rawalpindi', 33.597000, 73.047000,
      '40 people', 'Carpet', 1, 'parking,water,indoor,washrooms',
      5000, NULL, NULL, NULL, 60, 0.0, 0);

-- Opening hours: futsal open late (4 PM – 3 AM), others regular.
INSERT INTO venue_hours (venue_id, day_of_week, open_time, close_time)
SELECT v.id, d.dow,
       CASE v.id WHEN 1 THEN '16:00:00' WHEN 2 THEN '08:00:00' WHEN 6 THEN '07:00:00'
                 WHEN 7 THEN '10:00:00' ELSE '09:00:00' END,
       CASE v.id WHEN 1 THEN '03:00:00' WHEN 2 THEN '23:00:00' WHEN 6 THEN '21:00:00'
                 WHEN 7 THEN '23:59:00' ELSE '22:00:00' END
FROM venues v
JOIN (SELECT 1 dow UNION SELECT 2 UNION SELECT 3 UNION SELECT 4
      UNION SELECT 5 UNION SELECT 6 UNION SELECT 7) d
WHERE NOT (v.id = 8 AND d.dow = 7);   -- workshop space closed on Sundays

INSERT INTO venue_blocked_dates (venue_id, blocked_date) VALUES
  (1, DATE_ADD(CURDATE(), INTERVAL 10 DAY));

-- Bookings for Hamza (player 3), plus requests from others for the owner screens.
INSERT INTO bookings (id, client_uuid, venue_id, player_id, court_no, start_at, end_at,
                      players, note, total_price, status, responded_at) VALUES
  -- upcoming, accepted (Home "Your next match")
  (1, '00000000-0000-4000-8000-000000000001', 1, 3, 1,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '20:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '22:00:00'),
      10, 'We''ll bring our own ball. Can we get bibs?', 7600, 'accepted', NOW()),
  -- waiting for the owner (Pending tab, Owner home)
  (2, '00000000-0000-4000-8000-000000000002', 3, 3, 2,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '19:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '20:00:00'),
      4, NULL, 5000, 'pending', NULL),
  -- played last week and already reviewed (Past tab)
  (3, '00000000-0000-4000-8000-000000000003', 1, 3, 2,
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '21:00:00'),
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '22:00:00'),
      10, NULL, 3800, 'accepted', DATE_SUB(NOW(), INTERVAL 8 DAY)),
  -- played two days ago, not reviewed yet (shows "Rate your game")
  (4, '00000000-0000-4000-8000-000000000004', 2, 3, 1,
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 2 DAY), '16:00:00'),
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 2 DAY), '18:00:00'),
      22, 'Tape-ball match, 11 a side.', 12000, 'accepted', DATE_SUB(NOW(), INTERVAL 3 DAY)),
  -- other players' requests for Bilal's grounds (Owner Requests tabs)
  (5, '00000000-0000-4000-8000-000000000005', 1, 4, 1,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '18:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '19:00:00'),
      8, 'First time here, is parking free?', 3800, 'pending', NULL),
  (6, '00000000-0000-4000-8000-000000000006', 1, 5, 2,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '23:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '01:00:00'),
      10, 'Late-night game after office.', 6000, 'pending', NULL),
  (7, '00000000-0000-4000-8000-000000000007', 2, 5, 1,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '10:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '13:00:00'),
      22, NULL, 18000, 'declined', NOW()),
  (8, '00000000-0000-4000-8000-000000000008', 1, 4, 3,
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '20:00:00'),
      TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '21:00:00'),
      10, NULL, 3800, 'accepted', NOW());

INSERT INTO reviews (id, client_uuid, booking_id, venue_id, player_id, ground_rating,
                     owner_rating, tags, comment, created_at) VALUES
  (1, '00000000-0000-4000-8000-0000000000a1', 3, 1, 3, 5, 4,
      'good_turf,bright_lights,quick_replies',
      'Turf was in great shape and the lights are really bright. Will book again.',
      DATE_SUB(NOW(), INTERVAL 5 DAY));

-- A second review on Kickoff (from an older booking not shown above) keeps
-- the rating at 4.5 from 2 reviews, matching venues.rating_avg.
INSERT INTO bookings (id, client_uuid, venue_id, player_id, court_no, start_at, end_at,
                      players, total_price, status, responded_at) VALUES
  (9, '00000000-0000-4000-8000-000000000009', 1, 5, 1,
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 14 DAY), '20:00:00'),
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 14 DAY), '21:00:00'),
      10, 3800, 'accepted', DATE_SUB(NOW(), INTERVAL 15 DAY)),
  (10, '00000000-0000-4000-8000-000000000010', 2, 4, 1,
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '09:00:00'),
      TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '12:00:00'),
      22, 18000, 'accepted', DATE_SUB(NOW(), INTERVAL 21 DAY));

INSERT INTO reviews (id, client_uuid, booking_id, venue_id, player_id, ground_rating,
                     owner_rating, tags, comment, created_at) VALUES
  (2, '00000000-0000-4000-8000-0000000000a2', 9, 1, 5, 4, 5,
      'clean,friendly,on_time', 'Good court, owner was ready on time.',
      DATE_SUB(NOW(), INTERVAL 13 DAY)),
  (3, '00000000-0000-4000-8000-0000000000a3', 10, 2, 4, 5, 5,
      'good_turf,easy_parking', 'Proper wicket and plenty of parking.',
      DATE_SUB(NOW(), INTERVAL 19 DAY));

INSERT INTO saved_venues (user_id, venue_id) VALUES (3, 1), (3, 3), (3, 6);

INSERT INTO notifications (user_id, type, title, body, ref_id, is_read, created_at) VALUES
  (3, 'booking_accepted', 'Booking accepted',
      'Kickoff Futsal Arena accepted your request for tomorrow, 8–10 PM.', 1, 0, NOW()),
  (3, 'system', 'Rate your game',
      'How was Margalla Cricket Ground? Tell other players about it.', 4, 0,
      DATE_SUB(NOW(), INTERVAL 1 DAY)),
  (1, 'booking_request', 'New booking request',
      'Ayesha Raza wants Court 1 tomorrow, 6–7 PM.', 5, 0, NOW()),
  (1, 'booking_request', 'New booking request',
      'Usman Tariq wants Court 2 tomorrow, 11 PM – 1 AM.', 6, 0, NOW()),
  (2, 'booking_request', 'New booking request',
      'Hamza Khan wants Court 2 at Smash Padel Club.', 2, 0, NOW());
