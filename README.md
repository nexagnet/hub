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
