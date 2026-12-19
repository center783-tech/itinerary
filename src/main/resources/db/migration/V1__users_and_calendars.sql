CREATE TABLE app_user (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    email          VARCHAR(255) NOT NULL,
    password_hash  VARCHAR(255),
    display_name   VARCHAR(100) NOT NULL,
    time_zone      VARCHAR(64)  NOT NULL DEFAULT 'Asia/Taipei',
    email_verified BOOLEAN      NOT NULL DEFAULT FALSE,
    google_subject VARCHAR(255),
    created_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_app_user_email UNIQUE (email),
    CONSTRAINT uk_app_user_google_subject UNIQUE (google_subject)
);

CREATE TABLE calendar (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(100) NOT NULL,
    color       VARCHAR(7)   NOT NULL,
    owner_id    BIGINT       NOT NULL,
    is_personal BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_calendar_owner FOREIGN KEY (owner_id) REFERENCES app_user (id)
);

CREATE TABLE calendar_member (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    calendar_id    BIGINT      NOT NULL,
    user_id        BIGINT      NOT NULL,
    role           VARCHAR(20) NOT NULL,
    visible        BOOLEAN     NOT NULL DEFAULT TRUE,
    color_override VARCHAR(7),
    PRIMARY KEY (id),
    CONSTRAINT uk_calendar_member UNIQUE (calendar_id, user_id),
    CONSTRAINT fk_member_calendar FOREIGN KEY (calendar_id) REFERENCES calendar (id) ON DELETE CASCADE,
    CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE INDEX idx_calendar_member_user ON calendar_member (user_id);
