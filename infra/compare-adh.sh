#!/usr/bin/env bash
# Đối chiếu số tin mỗi ngày giữa adh và hub cho một tài khoản Zalo (phần nghiệm thu: ba ngày liền bằng nhau, 95% tin lưu trong 5 giây, RAM dưới 160 MB).
#   ./compare-adh.sh zalo-1 1       tham số 2 là số thứ tự tài khoản trong adh (bảng zalo_account)
#   ./compare-adh.sh zalo-1 1 7     xem 7 ngày gần nhất (mặc định 4, gồm cả hôm nay)
# Chỉ ĐỌC cả hai database. Chỉ in số đếm, không in nội dung tin hay mã Zalo.
# shellcheck source=infra/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
key="${1:-}"; acc="${2:-}"; days="${3:-4}"
[[ "$key" =~ ^zalo-[a-z0-9-]{1,40}$ && "$acc" =~ ^[0-9]{1,6}$ && "$days" =~ ^[1-9][0-9]?$ ]] || die "cách dùng: ./compare-adh.sh zalo-1 1 [số ngày]"
# shellcheck disable=SC2034  # dùng trong pg_sql của common.sh
PG=$(pg_container)

# Ngày theo giờ Việt Nam, đủ mọi ngày kể cả ngày không có tin.
days_sql="SELECT ((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - g) AS d FROM generate_series(0, $days - 1) g"
adh=$(pg_sql crm <<SQL
SELECT x.d, count(m.id) FILTER (WHERE m.direction = 'IN'), count(m.id) FILTER (WHERE m.direction = 'OUT')
FROM ($days_sql) x LEFT JOIN zalo_message m ON m.account_id = $acc AND btrim(m.body) <> '' AND (m.at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = x.d
GROUP BY x.d ORDER BY x.d
SQL
)
hub=$(pg_sql hub <<SQL
SELECT x.d, count(m.id) FILTER (WHERE m.direction = 'in'), count(m.id) FILTER (WHERE m.direction = 'out'),
       COALESCE(round((percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM m.received_at - m.sent_at)::float8)
                       FILTER (WHERE m.external_msg_id NOT LIKE 'adh-%'))::numeric, 1)::text, '-')
FROM ($days_sql) x
LEFT JOIN (SELECT m.* FROM message m JOIN channel_account a ON a.id = m.account_id WHERE a.platform = 'zalo' AND a.external_key = '$key') m
       ON (m.sent_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = x.d
GROUP BY x.d ORDER BY x.d
SQL
)
echo "$key: khách gửi và shop gửi, adh so với hub (giờ Việt Nam)"
join -t'|' <(echo "$adh") <(echo "$hub") | while IFS='|' read -r d ain aout hin hout p95; do
    note="khách: khớp"
    [ "$ain" = "$hin" ] || note="khách: LỆCH $((hin - ain))"
    echo "$d  khách adh=$ain hub=$hin  shop adh=$aout hub=$hout  95% tin lưu trong ${p95}s  $note"
done
echo "Tin shop gửi ở hub thường nhiều hơn vì có cả tin gõ trên điện thoại, và Tin 1 được tính theo từng tin ngắn."
