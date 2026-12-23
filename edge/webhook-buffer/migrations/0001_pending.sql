-- Tin chờ chuyển về hub. Hub nhận xong là xóa ngay; quá hạn (TTL_DAYS) cũng xóa.
CREATE TABLE pending (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    account     TEXT    NOT NULL,
    external_id TEXT    NOT NULL,
    message     TEXT    NOT NULL,
    created_at  INTEGER NOT NULL,
    UNIQUE (account, external_id)
);
