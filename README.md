# hub

Hộp thư chung nhiều kênh, nghiệp vụ hàng và vành đai vận hành. Đi kèm `nexagnet/adh` (adh vẫn giữ Khách và đơn, Chiến dịch và mời, Chính sách gửi).

Quyết định ngày 20/12/2026 của chủ dự án: làm theo tài liệu kiến trúc, **viết bằng Java**, chưa chuyển sang Go. Phạm vi và kế hoạch từng bước nằm trong tài liệu kiến trúc ("Kiến trúc mới cho ADH"), mục "Lộ trình" (bước 4 là dựng khung này).

## Chạy thử và kiểm tra

```
./mvnw verify                      # cần JDK 25
./mvnw -Djava.version=21 -Dmaven.compiler.release=21 verify   # nếu máy chỉ có JDK 21
```

Cấu hình qua biến môi trường: `DB_URL`, `DB_USER`, `DB_PASSWORD` (database riêng của dự án trong Postgres dùng chung, tối đa 4 kết nối). `GET /healthz` trả `ok` khi nối được Postgres.

## Trạng thái

- Đã có: nhận tin chữ hai chiều từ bộ nối (khách gửi, và tin tài khoản shop gửi đi, kể cả gõ trên điện thoại), giao diện xem tại `/hop-thu` (đăng nhập bằng mã quản trị, chỉ xem), đưa tin chữ cũ vào từ adh hoặc từ điện thoại (xem tài liệu triển khai), tự xóa nội dung tin sau 90 ngày, gói triển khai ([docs/TRIEN-KHAI.md](docs/TRIEN-KHAI.md)).
- Chưa có: gửi trả lời, Telegram, ảnh và ghi âm. Trạng thái cài trên máy chủ ghi ở mục 10 của [docs/QUY-TAC-DUNG-VPS.md](docs/QUY-TAC-DUNG-VPS.md).

## Hộp thư: nhận tin từ bộ nối (bước 4, bản đầu)

Chỉ ĐỌC: lưu tin chữ, không gửi gì. Tin do chính tài khoản gửi được nhận từ 23/12/2026 (người dùng duyệt). Ảnh, nhãn dán, ghi âm chưa được duyệt nên bị bỏ qua (đếm ở `skipped`).

| Biến môi trường | Việc |
|---|---|
| `HUB_INGEST_SECRET` | Bí mật chung với bộ nối để ký yêu cầu. Chưa đặt thì đường nhận tin tắt (503). |
| `HUB_ADMIN_TOKEN` | Mã quản trị để đăng nhập giao diện và khai báo tài khoản, từ 24 ký tự. Chưa đặt thì tắt (503). Đổi mã thì mọi phiên đăng nhập cũ mất hiệu lực. |
| `HUB_KEEP_DAYS` | Số ngày giữ nội dung tin, mặc định 90, tối thiểu 30; 0 là không xóa. Không bao giờ xóa danh tính khách. |
| `DB_MIGRATE_USER`, `DB_MIGRATE_PASSWORD` | Tài khoản chủ bảng để chạy migration; để trống thì dùng chung `DB_USER`. |

- `POST /api/ingest/messages`: tiêu đề `X-Hub-Timestamp` (giây) và `X-Hub-Signature` = HMAC-SHA256 thập lục phân của `timestamp + "." + thân`; lệch quá 5 phút bị từ chối. Thân: `{"account":{"platform":"zalo","key":"..."},"seq":1,"messages":[{"externalId":"...","from":{"externalId":"...","name":"..."},"direction":"in","kind":"text","text":"...","sentAt":"2026-12-20T10:00:00Z"}]}`. Tin shop gửi đi: `"to"` (khách) thay `"from"`, `"direction":"out"`. Tối đa 200 tin mỗi lần. Trùng theo (tài khoản, mã ngoài) thì không lưu lại. Lỗi ghi thì không lưu gì (bộ nối gửi lại).
- Đồng bộ tin cũ từ điện thoại (trang `/dong-bo`): người bấm thì hub ghi một việc, bộ nối tự đến hỏi bằng `POST /api/ingest/phone-sync/next` (200 `{"id","days"}` hoặc 204), đẩy tin qua `/messages` với `"history":true` và báo `POST /api/ingest/phone-sync/status`. Cùng cách ký. Chi tiết phía bộ nối: `docs/ZALO-BRIDGE-API.md` ở repo adh.
- `POST /api/admin/accounts`, `GET /api/inbox/conversations`, `GET /api/inbox/conversations/{id}/messages`: cần `Authorization: Bearer <HUB_ADMIN_TOKEN>`.
- Sổ `event` chỉ ghi mã số, không ghi nội dung tin hay tên.
