package com.studynexus.core.db

/**
 * Verbatim SQLite schema migrations 0001–0009 mirrored from StudyNexus Desktop.
 */
data class SqlMigration(
    val version: Int,
    val name: String,
    val sql: String,
)

object SchemaMigrations {
    const val LATEST_SCHEMA_VERSION = 9
    const val DEFAULT_ROADMAP_COLOR = "#3D6FB3"

    val CURATED_ROADMAP_COLORS: List<String> = listOf(
        "#3D6FB3",
        "#2E8B84",
        "#7A5BB0",
        "#B8613B",
        "#4A7C59",
        "#A85475",
        "#8C6D2E",
        "#526A82",
    )

    val MIGRATIONS: List<SqlMigration> = listOf(
        SqlMigration(
            version = 1,
            name = "0001_init",
            sql = """
CREATE TABLE settings (
    id                    TEXT PRIMARY KEY,
    singleton_guard       INTEGER NOT NULL UNIQUE DEFAULT 1 CHECK (singleton_guard = 1),
    name                  TEXT,
    nickname              TEXT,
    avatar_path           TEXT,
    timezone              TEXT NOT NULL DEFAULT 'UTC',
    time_format           TEXT NOT NULL DEFAULT '12h' CHECK (time_format IN ('12h', '24h')),
    default_timer_style   TEXT NOT NULL DEFAULT 'focus' CHECK (default_timer_style IN ('focus', 'pomodoro', 'continuous')),
    focus_duration_mins   INTEGER NOT NULL DEFAULT 25 CHECK (focus_duration_mins > 0),
    break_duration_mins   INTEGER NOT NULL DEFAULT 5 CHECK (break_duration_mins > 0),
    strict_focus          INTEGER NOT NULL DEFAULT 0 CHECK (strict_focus IN (0, 1)),
    timer_increment_mins  INTEGER NOT NULL DEFAULT 10 CHECK (timer_increment_mins > 0),
    auto_consume_freeze   INTEGER NOT NULL DEFAULT 1 CHECK (auto_consume_freeze IN (0, 1)),
    auto_start_pomodoro   INTEGER NOT NULL DEFAULT 0 CHECK (auto_start_pomodoro IN (0, 1)),
    show_quote            INTEGER NOT NULL DEFAULT 1 CHECK (show_quote IN (0, 1)),
    custom_quote_text     TEXT,
    custom_quote_author   TEXT,
    dashboard_metric      TEXT NOT NULL DEFAULT 'topics' CHECK (dashboard_metric IN ('topics', 'milestones')),
    daily_goal_minutes    INTEGER NOT NULL DEFAULT 60 CHECK (daily_goal_minutes >= 0),
    yearly_goal_hours     INTEGER NOT NULL DEFAULT 500 CHECK (yearly_goal_hours >= 0),
    created_at            TEXT NOT NULL,
    updated_at            TEXT NOT NULL
);

CREATE TABLE subject (
    id          TEXT PRIMARY KEY,
    name        TEXT NOT NULL,
    color       TEXT NOT NULL DEFAULT '#3D6FB3',
    icon        TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);

CREATE TABLE roadmap (
    id                   TEXT PRIMARY KEY,
    subject_id           TEXT REFERENCES subject(id) ON DELETE SET NULL,
    name                 TEXT NOT NULL,
    description          TEXT,
    color                TEXT NOT NULL DEFAULT '#3D6FB3',
    icon                 TEXT,
    status               TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'planned', 'paused', 'completed')),
    target_days          INTEGER NOT NULL DEFAULT 90 CHECK (target_days > 0),
    default_timer_style  TEXT NOT NULL DEFAULT 'focus' CHECK (default_timer_style IN ('focus', 'pomodoro', 'continuous')),
    scratchpad           TEXT,
    is_pinned            INTEGER NOT NULL DEFAULT 0 CHECK (is_pinned IN (0, 1)),
    archived_at          TEXT,
    created_at           TEXT NOT NULL,
    updated_at           TEXT NOT NULL
);
CREATE INDEX idx_roadmap_status ON roadmap(status);
CREATE INDEX idx_roadmap_archived_at ON roadmap(archived_at);

CREATE TABLE milestone (
    id             TEXT PRIMARY KEY,
    roadmap_id     TEXT NOT NULL REFERENCES roadmap(id) ON DELETE CASCADE,
    day_number     INTEGER NOT NULL,
    title          TEXT NOT NULL,
    objective      TEXT,
    status         TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'partial', 'completed', 'missed')),
    completed_at   TEXT,
    duration_days  INTEGER NOT NULL DEFAULT 7 CHECK (duration_days > 0),
    created_at     TEXT NOT NULL,
    updated_at     TEXT NOT NULL
);
CREATE INDEX idx_milestone_roadmap_day ON milestone(roadmap_id, day_number);

CREATE TABLE topic (
    id            TEXT PRIMARY KEY,
    milestone_id  TEXT NOT NULL REFERENCES milestone(id) ON DELETE CASCADE,
    title         TEXT NOT NULL,
    done          INTEGER NOT NULL DEFAULT 0 CHECK (done IN (0, 1)),
    position      INTEGER NOT NULL DEFAULT 0,
    completed_at  TEXT,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
);
CREATE INDEX idx_topic_milestone_pos ON topic(milestone_id, position);

CREATE TABLE resource (
    id          TEXT PRIMARY KEY,
    roadmap_id  TEXT NOT NULL REFERENCES roadmap(id) ON DELETE CASCADE,
    title       TEXT NOT NULL,
    url         TEXT NOT NULL,
    type        TEXT NOT NULL,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);
CREATE INDEX idx_resource_roadmap ON resource(roadmap_id);

CREATE TABLE session (
    id                TEXT PRIMARY KEY,
    roadmap_id        TEXT REFERENCES roadmap(id) ON DELETE SET NULL,
    subject_id        TEXT REFERENCES subject(id) ON DELETE SET NULL,
    topic_id          TEXT REFERENCES topic(id) ON DELETE SET NULL,
    title             TEXT NOT NULL,
    mode              TEXT NOT NULL DEFAULT 'focus' CHECK (mode IN ('focus', 'pomodoro', 'continuous')),
    duration_minutes  INTEGER NOT NULL CHECK (duration_minutes >= 1),
    interruptions     INTEGER NOT NULL DEFAULT 0 CHECK (interruptions >= 0),
    notes             TEXT,
    local_date        TEXT NOT NULL,
    created_at        TEXT NOT NULL,
    updated_at        TEXT NOT NULL
);
CREATE INDEX idx_session_created_at ON session(created_at);
CREATE INDEX idx_session_local_date ON session(local_date);
CREATE INDEX idx_session_roadmap ON session(roadmap_id);

CREATE TABLE schedule (
    id           TEXT PRIMARY KEY,
    roadmap_id   TEXT REFERENCES roadmap(id) ON DELETE SET NULL,
    title        TEXT NOT NULL,
    kind         TEXT NOT NULL DEFAULT 'class' CHECK (kind IN ('class', 'study', 'task', 'event')),
    day_of_week  INTEGER CHECK (day_of_week BETWEEN 0 AND 6),
    date         TEXT,
    start_time   TEXT NOT NULL,
    end_time     TEXT NOT NULL,
    color        TEXT,
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL,
    CHECK (day_of_week IS NOT NULL OR date IS NOT NULL)
);

CREATE TABLE schedule_completion (
    id           TEXT PRIMARY KEY,
    schedule_id  TEXT NOT NULL REFERENCES schedule(id) ON DELETE CASCADE,
    date         TEXT NOT NULL,
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL,
    UNIQUE (schedule_id, date)
);

CREATE TABLE one_off_task (
    id            TEXT PRIMARY KEY,
    title         TEXT NOT NULL,
    date          TEXT NOT NULL,
    time          TEXT,
    completed_at  TEXT,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
);
CREATE INDEX idx_one_off_task_date ON one_off_task(date);

CREATE TABLE calendar_source (
    id              TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    source_kind     TEXT NOT NULL CHECK (source_kind IN ('url', 'file')),
    ical_url        TEXT,
    raw_ics         TEXT,
    color           TEXT NOT NULL DEFAULT '#7A5BB0',
    active          INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
    last_synced_at  TEXT,
    created_at      TEXT NOT NULL,
    updated_at      TEXT NOT NULL
);

CREATE TABLE calendar_event (
    id                  TEXT PRIMARY KEY,
    calendar_source_id  TEXT NOT NULL REFERENCES calendar_source(id) ON DELETE CASCADE,
    uid                 TEXT,
    title               TEXT NOT NULL,
    description         TEXT,
    location            TEXT,
    start_at            TEXT NOT NULL,
    end_at              TEXT NOT NULL,
    is_all_day          INTEGER NOT NULL DEFAULT 0 CHECK (is_all_day IN (0, 1)),
    recurrence          TEXT,
    created_at          TEXT NOT NULL,
    updated_at          TEXT NOT NULL
);
CREATE INDEX idx_calendar_event_source ON calendar_event(calendar_source_id);

CREATE TABLE freeze_event (
    id             TEXT PRIMARY KEY,
    used_for_date  TEXT NOT NULL,
    freezes_used   INTEGER NOT NULL DEFAULT 1 CHECK (freezes_used > 0),
    created_at     TEXT NOT NULL,
    updated_at     TEXT NOT NULL
);
CREATE INDEX idx_freeze_event_date ON freeze_event(used_for_date);
            """.trimIndent(),
        ),
        SqlMigration(
            version = 2,
            name = "0002_timer_checkpoint",
            sql = """
CREATE TABLE timer_checkpoint (
    id                   TEXT PRIMARY KEY,
    singleton_guard      INTEGER NOT NULL UNIQUE DEFAULT 1 CHECK (singleton_guard = 1),
    mode                 TEXT NOT NULL CHECK (mode IN ('focus', 'pomodoro', 'continuous')),
    phase                TEXT NOT NULL CHECK (phase IN ('focus', 'break')),
    is_running           INTEGER NOT NULL DEFAULT 0 CHECK (is_running IN (0, 1)),
    focus_duration_secs  INTEGER NOT NULL CHECK (focus_duration_secs > 0),
    break_duration_secs  INTEGER NOT NULL CHECK (break_duration_secs > 0),
    auto_start_pomodoro  INTEGER NOT NULL DEFAULT 0 CHECK (auto_start_pomodoro IN (0, 1)),
    phase_target_secs    INTEGER NOT NULL CHECK (phase_target_secs >= 0),
    phase_elapsed_ms     INTEGER NOT NULL DEFAULT 0 CHECK (phase_elapsed_ms >= 0),
    session_focus_ms     INTEGER NOT NULL DEFAULT 0 CHECK (session_focus_ms >= 0),
    interruptions        INTEGER NOT NULL DEFAULT 0 CHECK (interruptions >= 0),
    title                TEXT NOT NULL,
    roadmap_id           TEXT REFERENCES roadmap(id) ON DELETE SET NULL,
    topic_id             TEXT REFERENCES topic(id) ON DELETE SET NULL,
    checkpointed_at      TEXT NOT NULL,
    created_at           TEXT NOT NULL,
    updated_at           TEXT NOT NULL
);
            """.trimIndent(),
        ),
        SqlMigration(
            version = 3,
            name = "0003_schedule_kind_work",
            sql = """
-- Allow 'work' in schedule.kind CHECK constraint while preserving existing data and FKs.
CREATE TABLE _tmp_schedule_completion AS SELECT * FROM schedule_completion;
DROP TABLE schedule_completion;

CREATE TABLE _tmp_schedule AS SELECT * FROM schedule;
DROP TABLE schedule;

CREATE TABLE schedule (
    id           TEXT PRIMARY KEY,
    roadmap_id   TEXT REFERENCES roadmap(id) ON DELETE SET NULL,
    title        TEXT NOT NULL,
    kind         TEXT NOT NULL DEFAULT 'class' CHECK (kind IN ('class', 'study', 'task', 'event', 'work')),
    day_of_week  INTEGER CHECK (day_of_week BETWEEN 0 AND 6),
    date         TEXT,
    start_time   TEXT NOT NULL,
    end_time     TEXT NOT NULL,
    color        TEXT,
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL,
    CHECK (day_of_week IS NOT NULL OR date IS NOT NULL)
);

INSERT INTO schedule SELECT * FROM _tmp_schedule;
DROP TABLE _tmp_schedule;

CREATE TABLE schedule_completion (
    id           TEXT PRIMARY KEY,
    schedule_id  TEXT NOT NULL REFERENCES schedule(id) ON DELETE CASCADE,
    date         TEXT NOT NULL,
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL,
    UNIQUE (schedule_id, date)
);

INSERT INTO schedule_completion SELECT * FROM _tmp_schedule_completion;
DROP TABLE _tmp_schedule_completion;
            """.trimIndent(),
        ),
        SqlMigration(
            version = 4,
            name = "0004_completed_tasks_cleanup",
            sql = """
-- Add auto-cleanup retention preference for completed one-off tasks.
ALTER TABLE settings
    ADD COLUMN completed_task_retention TEXT NOT NULL DEFAULT 'next_day'
    CHECK (completed_task_retention IN ('next_day', 'after_7_days', 'never'));
            """.trimIndent(),
        ),
        SqlMigration(
            version = 5,
            name = "0005_topic_notes_resources",
            sql = """
-- Add per-topic Markdown notes and JSON resource links.
ALTER TABLE topic ADD COLUMN notes_markdown TEXT;
ALTER TABLE topic ADD COLUMN resources_json TEXT NOT NULL DEFAULT '[]';
            """.trimIndent(),
        ),
        SqlMigration(
            version = 6,
            name = "0006_streak_policy",
            sql = """
-- Streak policy history (append-only) for deterministic replay without retroactive breakage.
CREATE TABLE IF NOT EXISTS streak_policy_history (
    id                 TEXT PRIMARY KEY,
    effective_from     TEXT NOT NULL UNIQUE,
    streak_mode        TEXT NOT NULL CHECK (streak_mode IN ('standard', 'strict', 'flexible')),
    min_daily_minutes  INTEGER NOT NULL CHECK (min_daily_minutes >= 10),
    rest_weekdays_json TEXT NOT NULL DEFAULT '[]',
    created_at         TEXT NOT NULL
);

INSERT OR IGNORE INTO streak_policy_history
    (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
VALUES
    ('baseline', '1970-01-01', 'standard', 15, '[]', '1970-01-01T00:00:00Z');
            """.trimIndent(),
        ),
        SqlMigration(
            version = 7,
            name = "0007_indexes",
            sql = """
-- Indexes-only performance migration (zero table/column changes).
CREATE INDEX IF NOT EXISTS idx_session_topic_id ON session(topic_id);
CREATE INDEX IF NOT EXISTS idx_session_roadmap_topic ON session(roadmap_id, topic_id);
CREATE INDEX IF NOT EXISTS idx_session_subject_id ON session(subject_id);
CREATE INDEX IF NOT EXISTS idx_roadmap_subject_id ON roadmap(subject_id);
CREATE INDEX IF NOT EXISTS idx_schedule_date ON schedule(date);
CREATE INDEX IF NOT EXISTS idx_schedule_day_of_week ON schedule(day_of_week);
CREATE INDEX IF NOT EXISTS idx_schedule_roadmap_id ON schedule(roadmap_id);
CREATE INDEX IF NOT EXISTS idx_schedule_completion_date ON schedule_completion(date);
CREATE INDEX IF NOT EXISTS idx_one_off_task_completed_at ON one_off_task(completed_at)
  WHERE completed_at IS NOT NULL;
            """.trimIndent(),
        ),
        SqlMigration(
            version = 8,
            name = "0008_schedule_repeat",
            sql = """
-- Dated routines can repeat every N days or months. `date` is the first date, so versions that do
-- not know these columns still show that one.
ALTER TABLE schedule ADD COLUMN repeat_unit TEXT CHECK (repeat_unit IN ('day', 'month'));
ALTER TABLE schedule ADD COLUMN repeat_every INTEGER CHECK (repeat_every > 0);
ALTER TABLE schedule ADD COLUMN repeat_until TEXT;
            """.trimIndent(),
        ),
        SqlMigration(
            version = 9,
            name = "0009_schedule_skipped_dates",
            sql = """
-- Dates on which a repeating routine does not take place, as a JSON array of YYYY-MM-DD.
ALTER TABLE schedule ADD COLUMN skipped_dates TEXT NOT NULL DEFAULT '[]';
            """.trimIndent(),
        ),
    )

    fun normalizeCuratedColor(raw: String): String {
        val normalized = raw.trim().uppercase()
        require(normalized in CURATED_ROADMAP_COLORS) {
            "Color '$raw' is not one of the 8 curated roadmap swatches."
        }
        return normalized
    }
}
