CREATE TABLE calendar_invitation (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    calendar_id BIGINT       NOT NULL,
    email       VARCHAR(255) NOT NULL,
    role        VARCHAR(20)  NOT NULL,
    invited_by  BIGINT       NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_invitation UNIQUE (calendar_id, email),
    CONSTRAINT fk_invitation_calendar FOREIGN KEY (calendar_id) REFERENCES calendar (id) ON DELETE CASCADE,
    CONSTRAINT fk_invitation_inviter FOREIGN KEY (invited_by) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE INDEX idx_invitation_email ON calendar_invitation (email);

CREATE TABLE booking_page (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id         BIGINT       NOT NULL,
    calendar_id      BIGINT       NOT NULL,
    slug             VARCHAR(40)  NOT NULL,
    title            VARCHAR(100) NOT NULL,
    description      TEXT,
    duration_minutes INT          NOT NULL,
    notice_hours     INT          NOT NULL,
    days_ahead       INT          NOT NULL,
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_booking_page_slug UNIQUE (slug),
    CONSTRAINT fk_booking_page_owner FOREIGN KEY (owner_id) REFERENCES app_user (id),
    CONSTRAINT fk_booking_page_calendar FOREIGN KEY (calendar_id) REFERENCES calendar (id) ON DELETE CASCADE
);

CREATE INDEX idx_booking_page_owner ON booking_page (owner_id);

-- day_of_week: 1 = Monday .. 7 = Sunday
CREATE TABLE booking_window (
    page_id     BIGINT NOT NULL,
    day_of_week INT    NOT NULL,
    start_time  TIME   NOT NULL,
    end_time    TIME   NOT NULL,
    CONSTRAINT fk_booking_window_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE
);

CREATE INDEX idx_booking_window_page ON booking_window (page_id);

CREATE TABLE booking (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    page_id      BIGINT        NOT NULL,
    event_id     BIGINT        NOT NULL,
    start_at     DATETIME(6)   NOT NULL,
    end_at       DATETIME(6)   NOT NULL,
    booker_name  VARCHAR(100)  NOT NULL,
    booker_email VARCHAR(255)  NOT NULL,
    note         VARCHAR(1000),
    cancel_token VARCHAR(40)   NOT NULL,
    created_at   DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_booking_slot UNIQUE (page_id, start_at),
    CONSTRAINT uk_booking_token UNIQUE (cancel_token),
    CONSTRAINT fk_booking_page FOREIGN KEY (page_id) REFERENCES booking_page (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_event FOREIGN KEY (event_id) REFERENCES calendar_event (id) ON DELETE CASCADE
);
