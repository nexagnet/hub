-- Hộp thư chung: tài khoản kênh, danh tính, cuộc trò chuyện, tin, sổ sự kiện.
-- Mọi bảng dữ liệu người dùng có workspace_id. Mã của khách (Zalo...) luôn đi kèm tài khoản.

CREATE TABLE channel_account (
    id              bigserial PRIMARY KEY,
    workspace_id    bigint      NOT NULL REFERENCES workspace (id),
    platform        text        NOT NULL CHECK (platform IN ('zalo', 'telegram', 'email')),
    external_key    text        NOT NULL,
    display_name    text        NOT NULL,
    active          boolean     NOT NULL DEFAULT true,
    -- Hệ thống đang giữ quyền gửi của tài khoản này (cờ thật nằm ở bộ nối). NULL là chưa ai giữ.
    send_controller text        CHECK (send_controller IN ('adh', 'hub')),
    created_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (workspace_id, platform, external_key)
);

CREATE TABLE identity (
    id           bigserial PRIMARY KEY,
    workspace_id bigint      NOT NULL REFERENCES workspace (id),
    account_id   bigint      NOT NULL REFERENCES channel_account (id),
    external_id  text        NOT NULL,
    display_name text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, external_id)
);

CREATE TABLE conversation (
    id              bigserial PRIMARY KEY,
    workspace_id    bigint      NOT NULL REFERENCES workspace (id),
    account_id      bigint      NOT NULL REFERENCES channel_account (id),
    identity_id     bigint      NOT NULL REFERENCES identity (id),
    needs_human     boolean     NOT NULL DEFAULT false,
    last_message_at timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, identity_id)
);
CREATE INDEX conversation_recent_idx ON conversation (workspace_id, last_message_at DESC NULLS LAST);

-- Bản đầu chỉ nhận tin đến dạng chữ (direction = 'in', kind = 'text').
-- Tin do chính tài khoản gửi, ảnh, nhãn dán, ghi âm cần người dùng duyệt riêng (mục 12) nên chưa mở.
CREATE TABLE message (
    id              bigserial PRIMARY KEY,
    workspace_id    bigint      NOT NULL REFERENCES workspace (id),
    conversation_id bigint      NOT NULL REFERENCES conversation (id),
    account_id      bigint      NOT NULL REFERENCES channel_account (id),
    direction       text        NOT NULL CHECK (direction IN ('in')),
    kind            text        NOT NULL CHECK (kind IN ('text')),
    sender_kind     text        NOT NULL CHECK (sender_kind IN ('customer')),
    external_msg_id text        NOT NULL,
    body            text        NOT NULL,
    sent_at         timestamptz NOT NULL,
    received_at     timestamptz NOT NULL DEFAULT now(),
    bridge_seq      bigint,
    UNIQUE (account_id, external_msg_id)
);
CREATE INDEX message_conversation_idx ON message (conversation_id, sent_at DESC, id DESC);

-- Sổ sự kiện, ghi cùng giao dịch với dữ liệu. Payload chỉ chứa mã, không chứa nội dung tin hay tên.
CREATE TABLE event (
    id           bigserial PRIMARY KEY,
    workspace_id bigint      NOT NULL REFERENCES workspace (id),
    type         text        NOT NULL,
    payload      jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX event_type_idx ON event (type, id);
