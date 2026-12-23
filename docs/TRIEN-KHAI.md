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

Hub chỉ nghe ở `127.0.0.1:8082`. Từ 23/12/2026 (chủ dự án duyệt) Caddy của máy mở thêm `https://hub.43-134-105-89.sslip.io`, là địa chỉ tạm. Khối của hub trong `/etc/caddy/Caddyfile` tách riêng khối adh: chuyển tiếp về `127.0.0.1:8082`, thân yêu cầu tối đa 2 MB, có HSTS, bỏ header Server, không bật nhật ký truy cập. Bản trước khi thêm: `/etc/caddy/Caddyfile.bak-20261223-hub`. Muốn đóng lại thì bỏ khối đó rồi `caddy validate` và reload; Zalo 2 cũng ngừng chuyển tin.

Mã đăng nhập là `HUB_ADMIN_TOKEN` trong `infra/.env`. Nhập sai 5 lần thì địa chỉ mạng đó bị khóa 15 phút (đếm trong bộ nhớ, khởi động lại là hết). Vẫn không thay mã tự sinh bằng mã ngắn hay dễ đoán.

### Đăng nhập bằng tài khoản adh

Người dùng mở hộp thư, trình duyệt tự sang adh rồi quay lại; đang đăng nhập adh sẵn thì không phải gõ gì. Hub không thấy mật khẩu adh, chỉ nhận một vé sống 60 giây. Bật bằng cách đặt CÙNG một `HUB_LOGIN_SECRET` (`openssl rand -hex 32`) vào `infra/.env` của hub và của adh rồi tạo lại container app của cả hai. Khóa này khác `HUB_INGEST_SECRET` và không đưa sang MatBao. Trống ở một bên là tắt.

- `HUB_ADH_URLS` là các địa chỉ adh; hub chọn địa chỉ cùng tên miền với địa chỉ đang mở (`hub.x` đi với `adh.x`). Bên adh là `APP_HUB_URLS`.
- adh hỏng thì mở thẳng `/dang-nhap` và dùng mã quản trị.
- Phiên của hub sống 30 ngày và độc lập với adh: đăng xuất hay đổi mật khẩu adh không đuổi thiết bị đang mở hộp thư. Muốn đuổi mọi thiết bị thì đổi `HUB_ADMIN_TOKEN` rồi tạo lại container.

Từ 23/12/2026 còn có địa chỉ `https://hub.tim-truyen.win`, chạy song song. Mã hub không phụ thuộc tên miền: cookie và chuyển hướng đều theo địa chỉ đang mở, nên mỗi địa chỉ phải đăng nhập riêng. Bộ nối 2 vẫn dùng địa chỉ `sslip.io`.

## Nối bộ nối Zalo

Đặt ba biến `BRIDGE_HUB_URL`, `BRIDGE_HUB_SECRET` (bằng `HUB_INGEST_SECRET`) và `BRIDGE_HUB_ACCOUNT` (ví dụ `zalo-1`) cho bộ nối của adh. Bộ nối cùng máy dùng `http://hub:8080`; bộ nối ở máy khác bắt buộc dùng địa chỉ `https://`. Khai báo tài khoản ở hub trước, nếu không hub từ chối tin. Từ 23/12/2026 cả `zalo-1` (Tencent) và `zalo-2` (MatBao) đã nối.

Trên MatBao, `compose.yml` của bộ nối 2 khác `infra/docker-compose.bridge-only.yml` của adh (có dòng `name: adh-zalo-bridge-2`). Chỉ thêm từng dòng cần thiết; thay nguyên tệp có thể đổi tên volume và làm mất phiên đăng nhập Zalo.

## Tin cũ

Người dùng chốt ngày 23/12/2026: cả Zalo 1 và Zalo 2 chép từ adh (đã chép 334 tin); đồng bộ từ điện thoại để tắt. Mỗi tài khoản chỉ dùng MỘT cách, dùng cả hai thì tin bị trùng.

- **Chép từ adh:** `./import-adh.sh zalo-1 1 --dem` để xem số tin, rồi `./import-adh.sh zalo-1 1`. Chỉ đọc database của adh, chạy lại không nhân đôi. Lời nhắn kèm lời mời kết bạn không phải tin nhắn nên không được chép; hub lỡ có từ bản chép trước thì chạy lại lệnh là gỡ (bước gỡ vẫn chạy cả khi phần chép bị từ chối). adh chỉ có tin từ khoảng 01/12/2026. Chạy lần cuối NGAY TRƯỚC khi cài bản bộ nối biết đẩy tin shop gửi: từ tin shop gửi đầu tiên đẩy thẳng sang, script tự từ chối để không trùng.
- **Từ điện thoại (đang tắt), ví dụ cho Zalo 2:** đặt `BRIDGE_PHONE_SYNC_ENABLED=true`, chạy một lần `node src/fetch-zproto.mjs` trong container bộ nối. Ở hub đặt `HUB_PHONE_SYNC_ACCOUNTS=zalo-2` trong `infra/.env` rồi deploy lại. Sau đó người dùng bấm ở trang `/dong-bo` và bấm "Đồng bộ ngay" trên điện thoại.

## Tên khách

`./sync-names.sh zalo-1 1` và `./sync-names.sh zalo-2 2` lấy tên khách từ adh (chỉ đọc). Thêm `--dem` để chỉ đếm. Hộp thư hiện tên Zalo, chưa có thì hiện tên trên đơn. Khách mới vào hằng ngày nên đặt cron mỗi giờ:

```
7 * * * * cd ~/hub/infra && ./sync-names.sh zalo-1 1 >> sync-names.log 2>&1; ./sync-names.sh zalo-2 2 >> sync-names.log 2>&1
```

## Báo tin khách nhắn về điện thoại

Khách nhắn tin chữ thì điện thoại nhận thông báo ntfy; ấn vào là mở đúng cuộc trò chuyện (chưa đăng nhập thì đăng nhập xong vẫn về đúng chỗ đó). Bật:

1. Tạo tên kênh riêng, KHÔNG dùng chung với kênh báo lỗi của adh: `echo "hop-thu-$(openssl rand -hex 12)"`.
2. Đặt `HUB_NTFY_URL=https://ntfy.sh/<tên kênh>` vào `infra/.env`, rồi chạy `./deploy.sh <mã commit>`. Địa chỉ mở khi ấn là `HUB_PUBLIC_URL`, mặc định `https://hub.tim-truyen.win`.
3. Trong ứng dụng ntfy trên điện thoại, thêm kênh đó và cho phép thông báo.

Ai biết tên kênh đều đọc được thông báo, nên thông báo chỉ ghi tên tài khoản của shop và một liên kết có số thứ tự cuộc trò chuyện; không có nội dung tin, tên hay số điện thoại khách, không có mã đăng nhập. Tên kênh phải từ 16 ký tự, không ghi vào repo hay log.

Tin đầu báo trong vài giây. Khách nhắn tiếp thì cuộc đó báo lại sau ít nhất 2 phút. Quá 3 cuộc cùng lúc thì gộp một thông báo. Không báo tin shop gửi, tin cũ chép lại, tin quá 24 giờ. ntfy lỗi thì hub thử lại, thưa dần tới 15 phút; khởi động lại hub thì thông báo đang chờ bị bỏ, tin vẫn còn trong hộp thư. Tắt: để trống `HUB_NTFY_URL` rồi deploy lại.

## Cập nhật, lùi, gỡ, sao lưu

- Cập nhật: `git pull` rồi `./deploy.sh <mã commit mới>`. Script sao lưu trước; bản mới không khỏe thì tự quay về bản cũ. Migration không lùi theo.
- Sao lưu riêng database hub: `./deploy.sh backup`, tệp nằm ở `/var/backups/hub`, giữ 14 ngày. Tệp có tin của khách, không đưa ra ngoài khi chưa mã hóa. Sao lưu hằng ngày có mã hóa và đẩy lên R2 do `infra/backup.sh` của adh làm, khi `.env` của adh có `BACKUP_EXTRA_DBS=hub`.
- Tắt: `docker stop hub-hub-1`. adh vẫn chạy; bộ nối giữ tin chờ (tối đa 500 tin, 7 ngày) rồi đẩy lại khi hub sống.

## Nghiệm thu bước Hộp thư

Đạt khi ba ngày liền số tin khách gửi ở hai bên bằng nhau, 95% tin lưu trong 5 giây và hub dùng dưới 160 MB RAM. Kiểm bằng `./compare-adh.sh zalo-1 1` và `./compare-adh.sh zalo-2 <số thứ tự tài khoản 2>`: chỉ đọc, chỉ in số đếm. Ngày không có tin nào thì không tính là một ngày đạt.
