CREATE TABLE calendar_event (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    calendar_id         BIGINT       NOT NULL,
    title               VARCHAR(200) NOT NULL,
    description         TEXT,
    location            VARCHAR(200),
    all_day             BOOLEAN      NOT NULL DEFAULT FALSE,
    start_at            DATETIME(6)  NOT NULL,
    end_at              DATETIME(6)  NOT NULL,
    time_zone           VARCHAR(64)  NOT NULL,
    recurrence_freq     VARCHAR(10)  NOT NULL DEFAULT 'NONE',
    recurrence_interval INT          NOT NULL DEFAULT 1,
    recurrence_until    DATE,
    created_by          BIGINT       NOT NULL,
    created_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_event_calendar FOREIGN KEY (calendar_id) REFERENCES calendar (id) ON DELETE CASCADE,
    CONSTRAINT fk_event_creator FOREIGN KEY (created_by) REFERENCES app_user (id)
);

CREATE INDEX idx_event_calendar_start ON calendar_event (calendar_id, start_at);
