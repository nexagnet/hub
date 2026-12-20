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

Mới có khung: một điểm vào, `/healthz`, migration `V1` (bảng `workspace`), Dockerfile (heap tối đa 128 MB) và CI. Chưa có nghiệp vụ nào, chưa nhận hay gửi tin.

## Hộp thư: nhận tin từ bộ nối (bước 4, bản đầu)

Chỉ ĐỌC: lưu tin đến dạng chữ, không gửi gì. Tin do chính tài khoản gửi, ảnh, nhãn dán, ghi âm chưa được duyệt nên bị bỏ qua (đếm ở `skipped`).

| Biến môi trường | Việc |
|---|---|
| `HUB_INGEST_SECRET` | Bí mật chung với bộ nối để ký yêu cầu. Chưa đặt thì đường nhận tin tắt (503). |
| `HUB_ADMIN_TOKEN` | Mã quản trị để xem hộp thư và khai báo tài khoản. Chưa đặt thì tắt (503). |

- `POST /api/ingest/messages`: tiêu đề `X-Hub-Timestamp` (giây) và `X-Hub-Signature` = HMAC-SHA256 thập lục phân của `timestamp + "." + thân`; lệch quá 5 phút bị từ chối. Thân: `{"account":{"platform":"zalo","key":"..."},"seq":1,"messages":[{"externalId":"...","from":{"externalId":"...","name":"..."},"direction":"in","kind":"text","text":"...","sentAt":"2026-12-20T10:00:00Z"}]}`. Tối đa 200 tin mỗi lần. Trùng theo (tài khoản, mã ngoài) thì không lưu lại. Lỗi ghi thì không lưu gì (bộ nối gửi lại).
- `POST /api/admin/accounts`, `GET /api/inbox/conversations`, `GET /api/inbox/conversations/{id}/messages`: cần `Authorization: Bearer <HUB_ADMIN_TOKEN>`.
- Sổ `event` chỉ ghi mã số, không ghi nội dung tin hay tên.
