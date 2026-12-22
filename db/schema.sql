CREATE DATABASE IF NOT EXISTS inventory;
CREATE DATABASE IF NOT EXISTS checkout;
CREATE DATABASE IF NOT EXISTS catalog;
CREATE DATABASE IF NOT EXISTS payment;
CREATE DATABASE IF NOT EXISTS notification;

USE inventory;

CREATE TABLE IF NOT EXISTS inventory (
  store_id       VARCHAR(64)  NOT NULL,
  product_id     VARCHAR(64)  NOT NULL,
  available      INT          NOT NULL,
  reserved       INT          NOT NULL,
  confirmed_qty  INT          NOT NULL,
  seed_stock     INT          NOT NULL,
  version        BIGINT       NOT NULL,
  PRIMARY KEY (store_id, product_id),
  CONSTRAINT chk_stock_nonneg CHECK (available >= 0 AND reserved >= 0 AND confirmed_qty >= 0),
  CONSTRAINT chk_stock_balance CHECK (available + reserved + confirmed_qty = seed_stock)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reservations (
  id           CHAR(36)     NOT NULL PRIMARY KEY,
  store_id     VARCHAR(64)  NOT NULL,
  product_id   VARCHAR(64)  NOT NULL,
  user_id      VARCHAR(64)  NOT NULL,
  qty          INT          NOT NULL,
  status       VARCHAR(16)  NOT NULL,
  expires_at   DATETIME(3)  NOT NULL,
  created_at   DATETIME(3)  NOT NULL,
  updated_at   DATETIME(3)  NOT NULL,
  CONSTRAINT fk_res_inventory
    FOREIGN KEY (store_id, product_id) REFERENCES inventory (store_id, product_id),
  CONSTRAINT chk_res_qty CHECK (qty > 0),
  CONSTRAINT chk_res_status CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED', 'EXPIRED')),
  KEY idx_expiry (status, expires_at),
  KEY idx_store_product (store_id, product_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS outbox (
  id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id      CHAR(36)     NOT NULL,
  event_type    VARCHAR(64)  NOT NULL,
  aggregate_id  VARCHAR(140) NOT NULL,
  sequence_no   BIGINT       NOT NULL,
  payload       JSON         NOT NULL,
  status        VARCHAR(16)  NOT NULL,
  claimed_at    DATETIME(3)  NULL,
  published_at  DATETIME(3)  NULL,
  created_at    DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_event (event_id),
  CONSTRAINT chk_inv_outbox_status CHECK (status IN ('PENDING', 'CLAIMED', 'PUBLISHED')),
  KEY idx_pub (status, id)
) ENGINE=InnoDB;

USE checkout;

CREATE TABLE IF NOT EXISTS orders (
  id               CHAR(36)     NOT NULL PRIMARY KEY,
  reservation_id   CHAR(36)     NOT NULL,
  store_id         VARCHAR(64)  NOT NULL,
  product_id       VARCHAR(64)  NOT NULL,
  user_id          VARCHAR(64)  NOT NULL,
  qty              INT          NOT NULL,
  status           VARCHAR(24)  NOT NULL,
  payment_id       VARCHAR(64)  NULL,
  idempotency_key  VARCHAR(128) NOT NULL,
  created_at       DATETIME(3)  NOT NULL,
  updated_at       DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_idem (idempotency_key),
  UNIQUE KEY uq_reservation (reservation_id),
  CONSTRAINT chk_order_status CHECK (status IN ('PENDING_PAYMENT', 'CONFIRMED', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS idempotency (
  idem_key       VARCHAR(128) NOT NULL PRIMARY KEY,
  request_hash   CHAR(64)     NOT NULL,
  http_status    INT          NOT NULL,
  response_body  TEXT         NOT NULL,
  created_at     DATETIME(3)  NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS processed_webhooks (
  event_id    CHAR(36)    NOT NULL PRIMARY KEY,
  order_id    CHAR(36)    NOT NULL,
  created_at  DATETIME(3) NOT NULL,
  CONSTRAINT fk_webhook_order FOREIGN KEY (order_id) REFERENCES orders (id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS outbox (
  id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id      CHAR(36)     NOT NULL,
  event_type    VARCHAR(64)  NOT NULL,
  aggregate_id  VARCHAR(140) NOT NULL,
  sequence_no   BIGINT       NOT NULL,
  payload       JSON         NOT NULL,
  status        VARCHAR(16)  NOT NULL,
  claimed_at    DATETIME(3)  NULL,
  published_at  DATETIME(3)  NULL,
  created_at    DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_event (event_id),
  CONSTRAINT chk_chk_outbox_status CHECK (status IN ('PENDING', 'CLAIMED', 'PUBLISHED')),
  KEY idx_pub (status, id)
) ENGINE=InnoDB;

USE catalog;

CREATE TABLE IF NOT EXISTS product_view (
  store_id      VARCHAR(64)  NOT NULL,
  product_id    VARCHAR(64)  NOT NULL,
  name          VARCHAR(128) NOT NULL,
  available     INT          NOT NULL,
  reserved      INT          NOT NULL,
  confirmed_qty INT          NOT NULL,
  sequence_no   BIGINT       NOT NULL,
  updated_at    DATETIME(3)  NOT NULL,
  PRIMARY KEY (store_id, product_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS processed_events (
  event_id    CHAR(36)    NOT NULL PRIMARY KEY,
  consumed_at DATETIME(3) NOT NULL
) ENGINE=InnoDB;

USE payment;

CREATE TABLE IF NOT EXISTS payments (
  id               CHAR(36)    NOT NULL PRIMARY KEY,
  order_id         CHAR(36)    NOT NULL,
  reservation_id   CHAR(36)    NOT NULL,
  outcome          VARCHAR(16) NOT NULL,
  status           VARCHAR(16) NOT NULL,
  correlation_id   VARCHAR(64) NULL,
  webhook_due_at   DATETIME(3) NOT NULL,
  webhook_sent_at  DATETIME(3) NULL,
  created_at       DATETIME(3) NOT NULL,
  UNIQUE KEY uq_payment_order (order_id),
  CONSTRAINT chk_outcome CHECK (outcome IN ('SUCCESS', 'FAIL', 'TIMEOUT')),
  CONSTRAINT chk_pay_status CHECK (status IN ('PENDING', 'WEBHOOK_SENT', 'TIMED_OUT'))
) ENGINE=InnoDB;

USE notification;

CREATE TABLE IF NOT EXISTS notifications (
  id          CHAR(36)     NOT NULL PRIMARY KEY,
  event_id    CHAR(36)     NOT NULL,
  order_id    CHAR(36)     NOT NULL,
  user_id     VARCHAR(64)  NOT NULL,
  type        VARCHAR(32)  NOT NULL,
  message     VARCHAR(255) NOT NULL,
  created_at  DATETIME(3)  NOT NULL,
  UNIQUE KEY uq_notification_event (event_id)
) ENGINE=InnoDB;
