#!/usr/bin/env bash
# Lấy tên khách của một tài khoản Zalo từ adh sang hub để hộp thư không hiện "Khách 12". Chạy lại bao nhiêu lần cũng được.
#   ./sync-names.sh zalo-1 1        tham số 2 là số thứ tự tài khoản trong adh (bảng zalo_account)
#   ./sync-names.sh zalo-1 1 --dem  chỉ đếm, không ghi
# Hai loại tên để riêng: tên Zalo (customer.zalo_name, adh từ V90) vào display_name, tên trên đơn (customer.name) vào order_name.
# Tên trên đơn luôn theo adh: khách đã xóa bên adh thì hub cũng bỏ. Chỉ ĐỌC adh, không tạo khách mới ở hub, không in tên hay mã Zalo.
# shellcheck source=infra/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
key="${1:-}"; acc="${2:-}"
[[ "$key" =~ ^zalo-[a-z0-9-]{1,40}$ && "$acc" =~ ^[0-9]{1,6}$ ]] || die "cách dùng: ./sync-names.sh zalo-1 1 [--dem]"
case "${3:-}" in "") end=COMMIT ;; --dem) end=ROLLBACK ;; *) die "tham số lạ: $3" ;; esac
# shellcheck disable=SC2034  # dùng trong pg_sql của common.sh
PG=$(pg_container)

hub_id=$(pg_sql hub <<<"SELECT id FROM channel_account WHERE platform = 'zalo' AND external_key = '$key'")
[ -n "$hub_id" ] || die "hub chưa khai báo tài khoản $key"

# to_jsonb để chạy được cả khi adh chưa có cột zalo_name. Một mã Zalo gắn nhiều khách thì lấy lời mời mới nhất.
names=$(pg_sql crm <<SQL
COPY (SELECT DISTINCT ON (u.uid) u.uid, left(NULLIF(btrim(to_jsonb(c) ->> 'zalo_name'), ''), 200), left(NULLIF(btrim(c.name), ''), 200)
      FROM invitation i JOIN customer c ON c.id = i.customer_id CROSS JOIN LATERAL (VALUES (i.zalo_uid), (i.zalo_target_uid)) u(uid)
      WHERE i.account_id = $acc AND u.uid IS NOT NULL ORDER BY u.uid, i.id DESC) TO STDOUT
SQL
)
[ -n "$names" ] || die "adh không có khách nào của tài khoản số $acc"

result=$({
    echo "BEGIN; CREATE TEMP TABLE ten (uid text, zalo text, don text) ON COMMIT DROP; COPY ten FROM stdin;"
    printf '%s\n\\.\n' "$names"
    cat <<SQL
CREATE TEMP TABLE dem ON COMMIT DROP AS
SELECT count(*) FILTER (WHERE t.zalo IS DISTINCT FROM i.display_name AND t.zalo IS NOT NULL) AS zalo, count(*) FILTER (WHERE t.don IS DISTINCT FROM i.order_name) AS don
FROM identity i LEFT JOIN ten t ON t.uid = i.external_id WHERE i.account_id = $hub_id;
UPDATE identity i SET display_name = t.zalo FROM ten t WHERE i.account_id = $hub_id AND t.uid = i.external_id AND t.zalo IS NOT NULL AND t.zalo IS DISTINCT FROM i.display_name;
UPDATE identity i SET order_name = (SELECT t.don FROM ten t WHERE t.uid = i.external_id)
WHERE i.account_id = $hub_id AND i.order_name IS DISTINCT FROM (SELECT t.don FROM ten t WHERE t.uid = i.external_id);
SELECT dem.zalo, dem.don, (SELECT count(*) FROM identity WHERE account_id = $hub_id AND display_name IS NULL AND order_name IS NULL) FROM dem;
$end;
SQL
} | pg_sql hub)
IFS='|' read -r zalo don none <<<"$result"
[ "$end" = COMMIT ] && did="Đã" || did="Sẽ"
echo "$key: $did đổi $zalo tên Zalo và $don tên trên đơn; còn $none khách chưa có tên nào."
