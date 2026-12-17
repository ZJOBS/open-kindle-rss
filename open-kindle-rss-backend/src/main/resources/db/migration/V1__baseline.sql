-- Phase 0.2 baseline schema for open-kindle-rss.
-- Business tables live in the "app" schema. Quartz tables will use a separate schema later.
-- Timestamps are stored as UTC timestamptz; calendar-day windows are computed in application code.

CREATE SCHEMA IF NOT EXISTS app;

CREATE TABLE app.app_user (
    id uuid PRIMARY KEY,
    email_normalized varchar(320) NOT NULL,
    display_name varchar(200),
    status varchar(32) NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uq_app_user_email_normalized UNIQUE (email_normalized),
    CONSTRAINT ck_app_user_status CHECK (status IN ('ACTIVE', 'INVITED', 'DISABLED')),
    CONSTRAINT ck_app_user_email_not_blank CHECK (length(btrim(email_normalized)) > 0)
);

CREATE TABLE app.login_token (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    token_hash bytea NOT NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at timestamptz NOT NULL,
    request_ip_hash bytea,
    delivery_status varchar(32) NOT NULL,
    CONSTRAINT uq_login_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_login_token_delivery_status CHECK (
        delivery_status IN ('PENDING', 'SENDING', 'ACCEPTED', 'FAILED', 'UNCERTAIN')
    )
);

CREATE INDEX idx_login_token_user_created ON app.login_token (user_id, created_at DESC);

CREATE TABLE app.user_session (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    session_hash bytea NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    last_seen_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CONSTRAINT uq_user_session_hash UNIQUE (session_hash)
);

CREATE INDEX idx_user_session_user ON app.user_session (user_id);
CREATE INDEX idx_user_session_expires ON app.user_session (expires_at);

CREATE TABLE app.user_feed_group (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    name varchar(200) NOT NULL,
    position integer NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_user_feed_group_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT ck_user_feed_group_position CHECK (position >= 0)
);

CREATE INDEX idx_user_feed_group_user_position ON app.user_feed_group (user_id, position);

CREATE TABLE app.feed_source (
    id uuid PRIMARY KEY,
    feed_url text NOT NULL,
    site_url text,
    title text,
    description text,
    language varchar(32),
    status varchar(32) NOT NULL,
    poll_status varchar(32) NOT NULL,
    etag text,
    last_modified text,
    last_polled_at timestamptz,
    next_poll_at timestamptz,
    failure_count integer NOT NULL,
    lease_owner varchar(128),
    lease_until timestamptz,
    last_error_code varchar(64),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uq_feed_source_feed_url UNIQUE (feed_url),
    CONSTRAINT ck_feed_source_url_not_blank CHECK (length(btrim(feed_url)) > 0),
    CONSTRAINT ck_feed_source_status CHECK (status IN ('ACTIVE', 'DISABLED', 'INVALID')),
    CONSTRAINT ck_feed_source_poll_status CHECK (poll_status IN ('IDLE', 'POLLING', 'RETRY_WAIT')),
    CONSTRAINT ck_feed_source_failure_count CHECK (failure_count >= 0)
);

CREATE INDEX idx_feed_source_poll ON app.feed_source (poll_status, next_poll_at);

CREATE TABLE app.subscription (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    feed_source_id uuid NOT NULL REFERENCES app.feed_source (id),
    enabled boolean NOT NULL,
    display_name text,
    group_id uuid REFERENCES app.user_feed_group (id),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uq_subscription_user_source UNIQUE (user_id, feed_source_id)
);

CREATE INDEX idx_subscription_user_enabled ON app.subscription (user_id, enabled);
CREATE INDEX idx_subscription_feed_source ON app.subscription (feed_source_id);

CREATE TABLE app.feed_entry (
    id uuid PRIMARY KEY,
    feed_source_id uuid NOT NULL REFERENCES app.feed_source (id),
    dedupe_key text NOT NULL,
    external_id text,
    canonical_url text,
    title text NOT NULL,
    author text,
    summary text,
    published_at timestamptz,
    updated_at_source timestamptz,
    first_seen_at timestamptz NOT NULL,
    last_seen_at timestamptz NOT NULL,
    content_hash bytea,
    raw_metadata jsonb,
    CONSTRAINT uq_feed_entry_source_dedupe UNIQUE (feed_source_id, dedupe_key),
    CONSTRAINT ck_feed_entry_dedupe_not_blank CHECK (length(btrim(dedupe_key)) > 0),
    CONSTRAINT ck_feed_entry_title_not_blank CHECK (length(btrim(title)) > 0)
);

CREATE INDEX idx_feed_entry_source_published ON app.feed_entry (feed_source_id, published_at DESC);
CREATE INDEX idx_feed_entry_first_seen ON app.feed_entry (first_seen_at DESC);
CREATE INDEX idx_feed_entry_canonical_url ON app.feed_entry (canonical_url);

CREATE TABLE app.article_content (
    feed_entry_id uuid PRIMARY KEY REFERENCES app.feed_entry (id),
    status varchar(32) NOT NULL,
    sanitized_html text,
    plain_text text,
    extractor_name varchar(128),
    processor_version varchar(64),
    fetched_at timestamptz,
    attempt_count integer NOT NULL,
    next_attempt_at timestamptz,
    last_error_code varchar(64),
    lease_owner varchar(128),
    lease_until timestamptz,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_article_content_status CHECK (
        status IN ('PENDING', 'FETCHING', 'READY', 'UNAVAILABLE', 'RETRY_WAIT')
    ),
    CONSTRAINT ck_article_content_attempt_count CHECK (attempt_count >= 0)
);

CREATE INDEX idx_article_content_fetch ON app.article_content (status, next_attempt_at);

CREATE TABLE app.filter_rule (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    subscription_id uuid REFERENCES app.subscription (id),
    name varchar(200) NOT NULL,
    field varchar(16) NOT NULL,
    operator varchar(32) NOT NULL,
    value text NOT NULL,
    enabled boolean NOT NULL,
    position integer NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_filter_rule_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT ck_filter_rule_field CHECK (field IN ('TITLE', 'AUTHOR', 'SUMMARY', 'BODY')),
    CONSTRAINT ck_filter_rule_operator CHECK (
        operator IN ('CONTAINS', 'NOT_CONTAINS', 'EQUALS', 'REGEX')
    ),
    CONSTRAINT ck_filter_rule_position CHECK (position >= 0)
);

CREATE INDEX idx_filter_rule_user_enabled_position
    ON app.filter_rule (user_id, enabled, position);
CREATE INDEX idx_filter_rule_subscription ON app.filter_rule (subscription_id);

CREATE TABLE app.favorite (
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    feed_entry_id uuid NOT NULL REFERENCES app.feed_entry (id),
    created_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, feed_entry_id)
);

CREATE INDEX idx_favorite_user_created ON app.favorite (user_id, created_at DESC);

CREATE TABLE app.delivery_plan (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    enabled boolean NOT NULL,
    kindle_email varchar(320) NOT NULL,
    timezone varchar(64) NOT NULL,
    local_time time NOT NULL,
    schedule_config jsonb NOT NULL,
    rule_version integer NOT NULL,
    plan_version integer NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uq_delivery_plan_user UNIQUE (user_id),
    CONSTRAINT ck_delivery_plan_kindle_email_not_blank CHECK (length(btrim(kindle_email)) > 0),
    CONSTRAINT ck_delivery_plan_timezone_not_blank CHECK (length(btrim(timezone)) > 0),
    CONSTRAINT ck_delivery_plan_rule_version CHECK (rule_version > 0),
    CONSTRAINT ck_delivery_plan_plan_version CHECK (plan_version > 0)
);

CREATE TABLE app.delivery_batch (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.app_user (id),
    trigger_type varchar(16) NOT NULL,
    trigger_request_id uuid,
    window_start timestamptz NOT NULL,
    window_end timestamptz NOT NULL,
    timezone varchar(64) NOT NULL,
    plan_version integer NOT NULL,
    status varchar(32) NOT NULL,
    created_at timestamptz NOT NULL,
    build_started_at timestamptz,
    ready_at timestamptz,
    sent_at timestamptz,
    epub_filename text,
    epub_sha256 bytea,
    artifact_location text,
    last_error_code varchar(64),
    lease_owner varchar(128),
    lease_until timestamptz,
    resent_from_batch_id uuid REFERENCES app.delivery_batch (id),
    CONSTRAINT ck_delivery_batch_trigger_type CHECK (trigger_type IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT ck_delivery_batch_manual_request CHECK (
        trigger_type <> 'MANUAL' OR trigger_request_id IS NOT NULL
    ),
    CONSTRAINT ck_delivery_batch_window CHECK (window_end > window_start),
    CONSTRAINT ck_delivery_batch_plan_version CHECK (plan_version > 0),
    CONSTRAINT ck_delivery_batch_status CHECK (
        status IN (
            'PLANNED', 'BUILDING', 'READY', 'SENDING', 'SENT',
            'PARTIAL', 'FAILED', 'UNCERTAIN', 'CANCELLED'
        )
    )
);

CREATE UNIQUE INDEX uq_delivery_batch_scheduled_window
    ON app.delivery_batch (user_id, window_start, window_end, plan_version)
    WHERE trigger_type = 'SCHEDULED';
CREATE UNIQUE INDEX uq_delivery_batch_manual_request
    ON app.delivery_batch (user_id, trigger_request_id)
    WHERE trigger_type = 'MANUAL';
CREATE INDEX idx_delivery_batch_user_created ON app.delivery_batch (user_id, created_at DESC);
CREATE INDEX idx_delivery_batch_status_lease ON app.delivery_batch (status, lease_until);

CREATE TABLE app.delivery_batch_item (
    batch_id uuid NOT NULL REFERENCES app.delivery_batch (id),
    feed_entry_id uuid NOT NULL REFERENCES app.feed_entry (id),
    ordinal integer NOT NULL,
    title_snapshot text NOT NULL,
    author_snapshot text,
    source_title_snapshot text,
    url_snapshot text,
    published_at_snapshot timestamptz,
    sanitized_content_snapshot text NOT NULL,
    PRIMARY KEY (batch_id, feed_entry_id),
    CONSTRAINT uq_delivery_batch_item_ordinal UNIQUE (batch_id, ordinal),
    CONSTRAINT ck_delivery_batch_item_ordinal CHECK (ordinal >= 0)
);

CREATE INDEX idx_delivery_batch_item_entry ON app.delivery_batch_item (feed_entry_id);

CREATE TABLE app.delivery_attempt (
    id uuid PRIMARY KEY,
    batch_id uuid NOT NULL REFERENCES app.delivery_batch (id),
    attempt_no integer NOT NULL,
    status varchar(32) NOT NULL,
    started_at timestamptz,
    finished_at timestamptz,
    smtp_message_id text,
    recipient_hash bytea,
    error_code varchar(64),
    sanitized_detail text,
    CONSTRAINT uq_delivery_attempt_batch_attempt UNIQUE (batch_id, attempt_no),
    CONSTRAINT ck_delivery_attempt_attempt_no CHECK (attempt_no > 0),
    CONSTRAINT ck_delivery_attempt_status CHECK (
        status IN ('CREATED', 'SENDING', 'ACCEPTED', 'REJECTED', 'UNKNOWN')
    )
);

CREATE TABLE app.poll_run (
    id uuid PRIMARY KEY,
    feed_source_id uuid NOT NULL REFERENCES app.feed_source (id),
    started_at timestamptz NOT NULL,
    finished_at timestamptz,
    status varchar(32) NOT NULL,
    http_status integer,
    entries_seen integer NOT NULL,
    entries_inserted integer NOT NULL,
    duration_ms bigint,
    error_code varchar(64),
    response_etag text,
    response_last_modified text,
    CONSTRAINT ck_poll_run_status CHECK (status IN ('SUCCESS', 'NOT_MODIFIED', 'FAILED')),
    CONSTRAINT ck_poll_run_http_status CHECK (
        http_status IS NULL OR (http_status >= 100 AND http_status <= 599)
    ),
    CONSTRAINT ck_poll_run_entries_seen CHECK (entries_seen >= 0),
    CONSTRAINT ck_poll_run_entries_inserted CHECK (entries_inserted >= 0),
    CONSTRAINT ck_poll_run_entries_order CHECK (entries_inserted <= entries_seen),
    CONSTRAINT ck_poll_run_duration CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE INDEX idx_poll_run_source_started ON app.poll_run (feed_source_id, started_at DESC);
