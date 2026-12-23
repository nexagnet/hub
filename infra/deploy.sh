#!/usr/bin/env bash
# ./deploy.sh <mã commit đầy đủ>        cài hoặc cập nhật hub; hỏng thì tự quay về bản trước
# ./deploy.sh backup                    sao lưu database hub vào /var/backups/hub
# ./deploy.sh account zalo-1 "Tên"      khai báo một tài khoản kênh (tên tự đặt, không phải mã Zalo)
# shellcheck source=infra/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
PORT=$(env_get HUB_HOST_PORT); PORT=${PORT:-8082}
BACKUP_DIR=${HUB_BACKUP_DIR:-/var/backups/hub}

backup() {
    [ -d "$BACKUP_DIR" ] || mkdir -p "$BACKUP_DIR" 2>/dev/null || sudo -n install -d -m 700 -o "$(id -un)" "$BACKUP_DIR"
    local out
    out="$BACKUP_DIR/hub-$(date +%Y%m%d-%H%M%S).dump"
    docker exec "$PG" pg_dump -U crm -d hub -Fc >"$out.tmp" || { rm -f "$out.tmp"; die "sao lưu hỏng"; }
    mv "$out.tmp" "$out"
    find "$BACKUP_DIR" -name 'hub-*.dump' -mtime +14 -delete
    echo "Đã sao lưu: $out"
}

hub_container() { docker ps -aq --filter label=com.docker.compose.project=hub | head -n1; }

healthy() {
    for _ in $(seq 1 60); do
        [ "$(curl -fsS --max-time 3 "http://127.0.0.1:$PORT/healthz" 2>/dev/null || true)" = ok ] && return 0
        sleep 3
    done
    return 1
}

# sudo bỏ biến môi trường nên truyền HUB_TAG qua env.
up() { "${SUDO[@]}" env HUB_TAG="$1" docker compose --env-file "$ENV_FILE" up -d --no-build; }

case "${1:-}" in
backup) PG=$(pg_container); backup ;;
account)
    # Phải bắt đầu bằng tên kênh, nên mã Zalo (toàn số) không lọt.
    [[ "${2:-}" =~ ^[a-z]+-[a-z0-9-]{1,40}$ ]] || die "tên tài khoản phải ngắn như zalo-1, không phải mã Zalo"
    [ -n "${3:-}" ] || die "thiếu tên hiển thị"
    body=$(python3 -I -c 'import json,sys; print(json.dumps({"platform": sys.argv[1].split("-")[0], "key": sys.argv[1], "displayName": sys.argv[2]}))' "$2" "$3")
    code=$(curl -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' -d "$body" \
        -H @<(echo "Authorization: Bearer $(env_get HUB_ADMIN_TOKEN)") "http://127.0.0.1:$PORT/api/admin/accounts")
    case "$code" in 201) echo "Đã khai báo $2" ;; 409) echo "$2 đã có sẵn" ;; *) die "hub trả mã $code" ;; esac ;;
*)
    [[ "${1:-}" =~ ^[0-9a-f]{40}$ ]] || die "cần mã commit đầy đủ (40 ký tự) của main, hoặc: backup, account"
    [ -n "$(env_get HUB_DB_PASSWORD)" ] || die "chưa chạy ./setup-db.sh"
    PG=$(pg_container)
    free=$(awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo)
    old=""
    if [ -n "$(hub_container)" ]; then old=$(docker inspect -f '{{.Config.Image}}' "$(hub_container)"); old=${old##*:}; fi
    # Lần đầu phải còn 400 MB sau khi hub chiếm khoảng 160 MB; cập nhật thì cần 250 MB như adh.
    need=560; [ -n "$old" ] && need=250
    [ "$free" -ge "$need" ] || die "RAM khả dụng $free MB, cần $need MB"
    # hub cần tối đa 6 kết nối (4 của ứng dụng, 2 lúc chạy migration) và chừa 3 cho quản trị.
    slots=$(pg_sql postgres <<<"SELECT current_setting('max_connections')::int - count(*) FROM pg_stat_activity WHERE backend_type = 'client backend' AND datname IS DISTINCT FROM 'hub' AND pid <> pg_backend_pid()")
    [ "$slots" -ge 9 ] || die "Postgres chỉ còn $slots kết nối trống, cần 9 (nâng max_connections của adh trước)"
    docker pull -q "ghcr.io/nexagnet/hub:$1"
    backup
    up "$1"
    if healthy; then
        echo "Hub đang chạy bản $1"
        docker stats --no-stream --format '{{.Name}} {{.MemUsage}}' "$(hub_container)"
    elif [ -n "$old" ]; then
        docker logs --tail 40 "$(hub_container)" || true
        up "$old"; healthy && die "bản mới không khỏe, đã quay về $old (migration không lùi)"
        die "bản mới không khỏe và quay về $old cũng chưa khỏe"
    else
        docker logs --tail 40 "$(hub_container)" || true
        docker stop "$(hub_container)" >/dev/null || true
        die "hub không khỏe, đã dừng; adh không bị ảnh hưởng"
    fi ;;
esac
