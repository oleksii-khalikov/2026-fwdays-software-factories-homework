CREATE TABLE IF NOT EXISTS task (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    repository   TEXT    NOT NULL,
    issue_number INTEGER NOT NULL,
    title        TEXT    NOT NULL,
    body         TEXT    NOT NULL,
    labels       TEXT    NOT NULL,
    branch       TEXT    NOT NULL,
    state        TEXT    NOT NULL,
    not_before   INTEGER NOT NULL DEFAULT 0,
    pr_url       TEXT,
    error        TEXT,
    updated_at   INTEGER NOT NULL,
    UNIQUE (repository, issue_number)
);
