# shellcheck shell=bash disable=SC2034
# Hàm dùng chung cho các script triển khai hub. Không in mật khẩu.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
umask 077
ENV_FILE=".env"

# Người dùng không thuộc nhóm docker thì chạy qua sudo không hỏi mật khẩu (như deploy.sh của adh).
SUDO=()
if ! command docker info >/dev/null 2>&1; then SUDO=(sudo -n); fi
docker() { "${SUDO[@]}" env docker "$@"; }

die() { echo "DỪNG: $*" >&2; exit 1; }

# Container Postgres của adh, tìm theo nhãn compose (không đoán tên).
pg_container() {
    local id
    id=$(docker ps -q --filter label=com.docker.compose.project=adh --filter label=com.docker.compose.service=postgres)
    [ "$(wc -w <<<"$id")" = 1 ] || die "không tìm thấy đúng một container Postgres của adh đang chạy"
    echo "$id"
}

# SQL đọc từ đầu vào chuẩn (mật khẩu không nằm trên dòng lệnh). $1 = tên database.
pg_sql() { docker exec -i "$PG" psql -X -q -At -v ON_ERROR_STOP=1 -U crm -d "$1"; }

env_get() { [ -f "$ENV_FILE" ] && sed -n "s/^$1=//p" "$ENV_FILE" | tail -n1 || true; }
