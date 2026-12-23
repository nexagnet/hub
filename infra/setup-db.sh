#!/usr/bin/env bash
# Tạo database "hub" và hai tài khoản riêng trong Postgres của adh, sinh mật khẩu vào infra/.env (quyền 600).
# Chạy lại nhiều lần an toàn: không xóa gì, giữ mật khẩu đã có. KHÔNG đụng database của adh.
# shellcheck source=infra/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
# shellcheck disable=SC2034  # dùng trong pg_sql của common.sh
PG=$(pg_container)

# Tài khoản đã có sẵn mà infra/.env chưa có mật khẩu: chạy tiếp sẽ đặt mật khẩu MỚI cho chúng, nên phải nói rõ là nhận dùng lại.
if [ -z "$(env_get HUB_DB_PASSWORD)" ] || [ -z "$(env_get HUB_DB_OWNER_PASSWORD)" ]; then
    existing=$(pg_sql postgres <<<"SELECT string_agg(rolname, ', ') FROM pg_roles WHERE rolname IN ('hub_app', 'hub_migrate')")
    busy=$(pg_sql postgres <<<"SELECT count(*) FROM pg_stat_activity WHERE usename IN ('hub_app', 'hub_migrate')")
    [ "$busy" = 0 ] || die "tài khoản $existing đang có $busy kết nối; không đổi mật khẩu khi đang dùng"
    [ -z "$existing" ] || [ "${1:-}" = --adopt ] \
        || die "đã có sẵn tài khoản $existing. Nếu chưa ai dùng, chạy lại với --adopt để đặt mật khẩu mới (tệp mật khẩu cũ sẽ hết hiệu lực)"
fi

touch "$ENV_FILE"; chmod 600 "$ENV_FILE"
for name in HUB_DB_OWNER_PASSWORD HUB_DB_PASSWORD HUB_ADMIN_TOKEN HUB_INGEST_SECRET; do
    if [ -z "$(env_get "$name")" ]; then
        value=$(od -An -tx1 -N24 /dev/urandom | tr -d ' \n')
        [ "${#value}" = 48 ] || die "không sinh được $name"
        echo "$name=$value" >>"$ENV_FILE"
    fi
done
owner_pw=$(env_get HUB_DB_OWNER_PASSWORD); app_pw=$(env_get HUB_DB_PASSWORD)
[[ "$owner_pw$app_pw" =~ ^[0-9a-f]+$ ]] || die "mật khẩu database trong .env chỉ được gồm chữ số và a đến f"

pg_sql postgres <<SQL
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'hub_migrate') THEN CREATE ROLE hub_migrate; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'hub_app') THEN CREATE ROLE hub_app; END IF;
END \$\$;
ALTER ROLE hub_migrate LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 2 PASSWORD '$owner_pw';
ALTER ROLE hub_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 4 PASSWORD '$app_pw';
ALTER ROLE hub_app SET statement_timeout = '60s';
ALTER ROLE hub_app SET idle_in_transaction_session_timeout = '60s';
SQL
if [ "$(pg_sql postgres <<<"SELECT count(*) FROM pg_database WHERE datname = 'hub'")" = 0 ]; then
    pg_sql postgres <<<"CREATE DATABASE hub OWNER hub_migrate"
fi
pg_sql hub <<'SQL'
ALTER DATABASE hub OWNER TO hub_migrate;
REVOKE ALL ON DATABASE hub FROM PUBLIC;
GRANT CONNECT ON DATABASE hub TO hub_app;
ALTER SCHEMA public OWNER TO hub_migrate;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO hub_app;
ALTER DEFAULT PRIVILEGES FOR ROLE hub_migrate IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO hub_app;
ALTER DEFAULT PRIVILEGES FOR ROLE hub_migrate IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO hub_app;
SQL
echo "Xong: database hub, tài khoản hub_migrate và hub_app. Mật khẩu nằm trong infra/.env, không in ra."
