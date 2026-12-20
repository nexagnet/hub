-- Khởi tạo hộp thư. workspace_id có từ ngày đầu để sau này nhiều gia đình hay cửa hàng dùng chung được.
CREATE TABLE workspace (
    id         bigserial PRIMARY KEY,
    name       text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO workspace (name) VALUES ('Mặc định');
