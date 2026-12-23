# Cài hub lên máy đang chạy adh

Hub dùng Postgres của adh nhưng với database `hub` và hai tài khoản riêng: `hub_migrate` (chỉ chạy migration) và `hub_app` (chỉ đọc ghi dữ liệu). Không lệnh nào dưới đây sửa container, cấu hình hay database của adh. Làm ngoài khung giờ gửi 08:00 đến 22:00.

## Trước khi cài

1. Ảnh `ghcr.io/nexagnet/hub:<mã commit>` đã được workflow `image` dựng xong, và máy chủ kéo được ảnh đó.
2. Postgres còn từ 9 kết nối trống và RAM khả dụng từ 560 MB. `deploy.sh` tự kiểm hai điều này và từ chối nếu thiếu.

## Cài lần đầu

```
git clone https://github.com/nexagnet/hub ~/hub && cd ~/hub/infra
./setup-db.sh                         # tạo database, tài khoản và infra/.env (mật khẩu tự sinh, không in ra)
./deploy.sh <mã commit đầy đủ>        # cài, chờ khỏe, in RAM đang dùng
./deploy.sh account zalo-1 "Zalo 1"   # khai báo tài khoản kênh; tên tự đặt, không dùng mã Zalo
```

Nếu tài khoản `hub_app` hay `hub_migrate` đã có sẵn, `setup-db.sh` dừng lại; khi chắc chưa ai dùng thì chạy `./setup-db.sh --adopt` để đặt mật khẩu mới.

Kiểm: `curl http://127.0.0.1:8082/healthz` trả `ok`.

## Mở giao diện

Hub chỉ nghe ở `127.0.0.1:8082`. Xem riêng qua SSH: `ssh -L 8082:127.0.0.1:8082 <máy chủ>` rồi mở `http://localhost:8082`. Mở ra Internet là việc riêng, cần chủ dự án đồng ý: thêm một khối tên miền vào Caddy của máy, trỏ về `127.0.0.1:8082`, chỉ dùng HTTPS. Mã đăng nhập là `HUB_ADMIN_TOKEN` trong `infra/.env`.

## Nối bộ nối Zalo

Đặt ba biến `BRIDGE_HUB_URL`, `BRIDGE_HUB_SECRET` (bằng `HUB_INGEST_SECRET`) và `BRIDGE_HUB_ACCOUNT` (ví dụ `zalo-1`) cho bộ nối của adh. Bộ nối cùng máy dùng `http://hub:8080`; bộ nối ở máy khác bắt buộc dùng địa chỉ `https://`. Khai báo tài khoản ở hub trước, nếu không hub từ chối tin.

## Cập nhật, lùi, gỡ, sao lưu

- Cập nhật: `git pull` rồi `./deploy.sh <mã commit mới>`. Script sao lưu trước; bản mới không khỏe thì tự quay về bản cũ. Migration không lùi theo.
- Sao lưu riêng database hub: `./deploy.sh backup`, tệp nằm ở `/var/backups/hub`, giữ 14 ngày. Tệp có tin của khách, không đưa ra ngoài khi chưa mã hóa.
- Tắt: `docker stop hub-hub-1`. adh vẫn chạy; bộ nối giữ tin chờ (tối đa 500 tin, 7 ngày) rồi đẩy lại khi hub sống.
