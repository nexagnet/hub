-- Đồng bộ tin chữ cũ từ điện thoại. Người dùng duyệt ngày 23/12/2026: lấy cả tin khách gửi và tin shop đã gửi.
-- Ảnh, nhãn dán, ghi âm vẫn chưa được duyệt.
ALTER TABLE message DROP CONSTRAINT message_direction_check;
ALTER TABLE message DROP CONSTRAINT message_sender_kind_check;
ALTER TABLE message ADD CONSTRAINT message_direction_sender_check
    CHECK ((direction = 'in' AND sender_kind = 'customer') OR (direction = 'out' AND sender_kind = 'shop'));

-- Mỗi dòng là một lần người dùng bấm "Đồng bộ tin cũ". Bộ nối tự đến nhận việc rồi báo tiến độ.
CREATE TABLE phone_sync (
    id           bigserial PRIMARY KEY,
    workspace_id bigint      NOT NULL REFERENCES workspace (id),
    account_id   bigint      NOT NULL REFERENCES channel_account (id),
    status       text        NOT NULL DEFAULT 'requested'
                 CHECK (status IN ('requested', 'running', 'waiting_phone', 'receiving', 'done', 'failed')),
    received     integer     NOT NULL DEFAULT 0,
    chats        integer,
    error        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX phone_sync_active_idx ON phone_sync (account_id) WHERE status NOT IN ('done', 'failed');
CREATE INDEX phone_sync_recent_idx ON phone_sync (account_id, id DESC);
