#!/usr/bin/env bash
# Chép MỘT LẦN tin cũ của một tài khoản Zalo từ sổ tin của adh (bảng zalo_message, có từ 01/12/2026) sang hub, cả hai chiều.
#   ./import-adh.sh zalo-1 1        tham số 2 là số thứ tự tài khoản trong adh (bảng zalo_account)
#   ./import-adh.sh zalo-1 1 --dem  chỉ đếm, không chép
# Chỉ ĐỌC database của adh. Chạy lại không nhân đôi tin (mã "adh-<số dòng>"). Không in nội dung tin hay mã Zalo.
# shellcheck source=infra/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
key="${1:-}"; acc="${2:-}"
[[ "$key" =~ ^zalo-[a-z0-9-]{1,40}$ && "$acc" =~ ^[0-9]{1,6}$ ]] || die "cách dùng: ./import-adh.sh zalo-1 1 [--dem]"
case "${3:-}" in "" | --dem) ;; *) die "tham số lạ: $3" ;; esac
PORT=$(env_get HUB_HOST_PORT); PORT=${PORT:-8082}
# shellcheck disable=SC2034  # dùng trong pg_sql của common.sh
PG=$(pg_container)

read -r hub_id from_phone live <<<"$(pg_sql hub <<SQL
SELECT a.id || ' ' || count(m.id) FILTER (WHERE m.direction = 'out' AND m.external_msg_id NOT LIKE 'adh-%') || ' '
       || COALESCE(extract(epoch FROM min(m.sent_at) FILTER (WHERE m.external_msg_id NOT LIKE 'adh-%')), extract(epoch FROM now()))
FROM channel_account a LEFT JOIN message m ON m.account_id = a.id
WHERE a.platform = 'zalo' AND a.external_key = '$key' GROUP BY a.id
SQL
)"
[ -n "${hub_id:-}" ] || die "hub chưa khai báo tài khoản $key"
[ "$from_phone" = 0 ] || die "$key đã đồng bộ từ điện thoại; chép thêm từ adh sẽ bị trùng tin"

# Tin khách gửi từ lúc bộ nối bắt đầu đẩy thẳng sang hub thì hub đã có, chỉ chép phần trước đó (chừa 1 phút vì giờ hai bên có thể lệch nhẹ). Tin shop gửi thì hub chưa từng có.
rows() {
    pg_sql crm <<SQL
SELECT json_build_object('externalId', 'adh-' || m.id, 'kind', 'text', 'text', m.body, 'direction', lower(m.direction),
         CASE m.direction WHEN 'OUT' THEN 'to' ELSE 'from' END, json_build_object('externalId', i.uid),
         'sentAt', to_char(m.at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
FROM zalo_message m
JOIN LATERAL (SELECT COALESCE(zalo_uid, zalo_target_uid) AS uid FROM invitation
              WHERE customer_id = m.customer_id AND account_id = m.account_id AND COALESCE(zalo_uid, zalo_target_uid) IS NOT NULL
              ORDER BY id DESC LIMIT 1) i ON true
WHERE m.account_id = $acc AND btrim(m.body) <> '' AND (m.direction = 'OUT' OR m.at < to_timestamp($live) - interval '1 minute')
ORDER BY m.id
SQL
}

if [ "${3:-}" = --dem ]; then echo "Sẽ chép $(rows | wc -l) tin."; exit 0; fi
[ -n "$(env_get HUB_INGEST_SECRET)" ] || die "infra/.env chưa có HUB_INGEST_SECRET"
rows | python3 -I -c '
import hashlib, hmac, itertools, json, sys, time, urllib.request
key, port, env = sys.argv[1:4]
secret = [l.split("=", 1)[1].strip() for l in open(env) if l.startswith("HUB_INGEST_SECRET=")][-1].encode()
total = {"stored": 0, "duplicates": 0, "skipped": 0}
while lot := [json.loads(l) for l in itertools.islice(sys.stdin, 100)]:
    body = json.dumps({"account": {"platform": "zalo", "key": key}, "history": True, "messages": lot}).encode()
    ts = str(int(time.time()))
    sign = hmac.new(secret, ts.encode() + b"." + body, hashlib.sha256).hexdigest()
    req = urllib.request.Request(f"http://127.0.0.1:{port}/api/ingest/messages", body,
        {"Content-Type": "application/json", "X-Hub-Timestamp": ts, "X-Hub-Signature": sign})
    with urllib.request.urlopen(req, timeout=30) as res:
        got = json.load(res)
    for k in total:
        total[k] += got[k]
stored, dup, skip = total["stored"], total["duplicates"], total["skipped"]
print(f"Đã chép {stored} tin; {dup} tin đã có sẵn; {skip} tin bị bỏ qua.")
' "$key" "$PORT" "$ENV_FILE"
