-- 스키마 설계 의도와 인덱스 선택 이유는 docs/cs/03-database-index.md 참고

CREATE TABLE member (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    name          VARCHAR(50)  NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_email (email)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concert (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    title      VARCHAR(200) NOT NULL,
    venue      VARCHAR(200) NOT NULL,
    starts_at  DATETIME(6)  NOT NULL,
    open_at    DATETIME(6)  NOT NULL,   -- 예매 오픈 시각
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_concert_starts_at (starts_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE seat (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    concert_id  BIGINT      NOT NULL,
    seat_no     VARCHAR(10) NOT NULL,
    grade       VARCHAR(10) NOT NULL,
    price       INT         NOT NULL,
    status      VARCHAR(16) NOT NULL,    -- AVAILABLE / HELD / SOLD
    held_by     BIGINT      NULL,
    held_until  DATETIME(6) NULL,
    version     BIGINT      NOT NULL DEFAULT 0,  -- 낙관적 락
    PRIMARY KEY (id),
    UNIQUE KEY uk_seat_concert_no (concert_id, seat_no),
    -- "이 공연의 예매 가능 좌석" 조회: 동등 조건 두 개 → 복합 인덱스의 선두 컬럼으로
    KEY idx_seat_concert_status (concert_id, status),
    -- 만료 홀드 해제 배치: status = 'HELD' AND held_until < now
    KEY idx_seat_status_held_until (status, held_until),
    CONSTRAINT fk_seat_concert FOREIGN KEY (concert_id) REFERENCES concert (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE reservation (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    member_id   BIGINT      NOT NULL,
    seat_id     BIGINT      NOT NULL,
    status      VARCHAR(16) NOT NULL,    -- PENDING / CONFIRMED / CANCELLED / EXPIRED
    amount      INT         NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    created_at  DATETIME(6) NOT NULL,
    updated_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_reservation_member_created (member_id, created_at),
    KEY idx_reservation_seat (seat_id),
    KEY idx_reservation_status_expires (status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE payment (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    reservation_id   BIGINT       NOT NULL,
    member_id        BIGINT       NOT NULL,
    amount           INT          NOT NULL,
    discount         INT          NOT NULL DEFAULT 0,
    idempotency_key  VARCHAR(64)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,  -- APPROVED / FAILED
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    -- 같은 멱등 키로 두 번 결제되는 것을 DB가 최종적으로 막는다 (Redis가 1차 방어)
    UNIQUE KEY uk_payment_idempotency (member_id, idempotency_key),
    UNIQUE KEY uk_payment_reservation (reservation_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE coupon (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    name          VARCHAR(100) NOT NULL,
    discount      INT         NOT NULL,
    total_quantity INT        NOT NULL,
    created_at    DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE coupon_issue (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    coupon_id  BIGINT      NOT NULL,
    member_id  BIGINT      NOT NULL,
    used       BOOLEAN     NOT NULL DEFAULT FALSE,
    issued_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_coupon_issue (coupon_id, member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Transactional Outbox: 비즈니스 변경과 "보낼 이벤트"를 같은 트랜잭션에 기록
CREATE TABLE outbox_event (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       CHAR(36)     NOT NULL,
    aggregate_type VARCHAR(50)  NOT NULL,
    aggregate_id   VARCHAR(50)  NOT NULL,
    event_type     VARCHAR(50)  NOT NULL,
    payload        JSON         NOT NULL,
    status         VARCHAR(16)  NOT NULL,   -- PENDING / SENT / FAILED
    attempts       INT          NOT NULL DEFAULT 0,
    created_at     DATETIME(6)  NOT NULL,
    sent_at        DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_event_id (event_id),
    KEY idx_outbox_status_id (status, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 멱등 컨슈머: 이미 처리한 event_id는 PK 충돌로 걸러낸다
CREATE TABLE processed_event (
    event_id     CHAR(36)    NOT NULL,
    consumer     VARCHAR(50) NOT NULL,
    processed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (event_id, consumer)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE notification (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    member_id  BIGINT       NOT NULL,
    message    VARCHAR(500) NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_notification_member (member_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
