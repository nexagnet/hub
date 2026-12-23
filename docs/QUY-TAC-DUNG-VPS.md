# Quy tắc dùng chung VPS 2 GB

Dành cho mọi dự án mới và dự án dùng chung (adh, hub và các dự án sau). Đọc trước khi thêm bất cứ thứ gì lên VPS. Cập nhật 20/12/2026 (bản sửa: shared_buffers thật là 32 MB, thêm ngân sách kết nối, trạng thái `cpus` và tài khoản ít quyền của adh).

**Cách đọc số:** mỗi con số ghi rõ là **ĐO** (có số đo thật, kèm ngày) hay **ƯỚC** (ước tính, chưa đo, đừng coi là cam kết).

## 1. Bản đọc nhanh (cho người không đọc mã)

1. Máy chỉ có khoảng 2 GB RAM. Mọi thứ thêm vào phải xin "chỗ" trước, bằng một bảng ghi RAM dự kiến.
2. Sau khi thêm hub, chạy thật dự kiến khoảng 560 đến 600 MB (đã gồm Docker, ƯỚC), còn lại là chỗ trống cho hệ điều hành và lúc cao điểm. Nếu RAM trống dưới 300 MB thì phải báo, dưới 250 MB thì không được triển khai thêm.
3. Mọi dự án dùng chung MỘT Postgres, nhưng mỗi dự án có database riêng và tài khoản riêng, tối đa 4 kết nối. Không được đọc dữ liệu của nhau.
4. Mọi dịch vụ chạy trong container có giới hạn RAM. Không có giới hạn thì không được chạy.
5. Không chạy phiên Claude hay Codex trên VPS (ăn khoảng 200 MB, đo 20/12). Không đụng legal-office. Không thêm Redis, RabbitMQ, Chatwoot hay dịch vụ nặng.
6. Việc nào ghi lên server hay Cloudflare cũng phải được chủ dự án duyệt từng việc.

## 2. Máy và số đo

| Thứ | Số | Loại |
|---|---|---|
| RAM tổng của VPS Tencent | 1963 MB | ĐO |
| RAM đã dùng, khả dụng, swap dùng (khi còn phiên claude và codex) | 630 MB, 1135 MB, 112 MB | ĐO 20/12 |
| adh app (Java, Spring) | 202 MB, giới hạn 512 | ĐO 20/12 |
| Postgres dùng chung | 77 MB, giới hạn 256 (shared_buffers **32 MB**, tối đa 20 kết nối, work_mem 4 MB) | RAM ĐO 20/12; `shared_buffers=32MB` là số máy chủ thật đang chạy (đã đặt tay trên máy, RUNBOOK adh mục B.5-bis ghi 05/12). Bản đầu của tài liệu này và `docker-compose.shared.yml` cũ ghi 64 MB là SAI so với máy thật; compose của adh đã sửa thành 32MB (PR nexagnet/adh#328) |
| Bộ nối Zalo tài khoản 1 | 45 MB, giới hạn 160 | ĐO 20/12 |
| Caddy | 20 MB | ĐO 20/12 |
| Docker (dockerd và containerd) | 94 MB | ĐO 20/12 |
| Cộng phần của adh (app, Postgres, bộ nối, Caddy) | 344 MB; cộng Docker là 438 MB | ĐO 20/12 |
| Phiên claude remote-control | 90 MB | ĐO 20/12, chủ dự án nói sẽ gỡ |
| Codex app-server và phần phụ | 71 MB và 36 MB (cộng khoảng 107 MB) | ĐO 20/12, chủ dự án nói sẽ gỡ |
| cloudflared | chưa có số | CHƯA ĐO |
| RAM khả dụng sau khi gỡ claude và codex | khoảng 1,33 GB | ƯỚC (1135 cộng khoảng 200) |
| Dịch vụ hub (Java, heap tối đa 128 MB) | 120 đến 160 MB | ƯỚC, chưa đo |
| Tổng khi có adh, Docker và hub | khoảng 560 đến 600 MB | ƯỚC (438 cộng 120 đến 160) |
| Dịch vụ mẫu nhỏ: Go 21, Rust 8, Node 90 MB | ĐO 20/12 trên máy đám mây, không phải VPS này | ĐO |
| VPS MatBao (6 GB; dùng chung với dự án khác, không phải của adh) | đã dùng 1722 MB, khả dụng 4198 MB; bộ nối Zalo 2 chiếm 46 MB, adh-caddy 21 MB | ĐO 20/12 |

Ghi chú: số khả dụng 1135 MB là lúc còn phiên claude và codex chạy. Phần còn lại trên MatBao thuộc dự án khác, không đụng vào.

## 3. Ngân sách RAM cho từng dự án

- Tổng giới hạn (`mem_limit`) của mọi container: không quá khoảng **1350 MB** (adh 512 + hub 256 + Postgres 256 + bộ nối 160 + Caddy 128 = 1312). Đây là mức trần, không phải mức dùng; mức dùng thật dự kiến khoảng 560 đến 600 MB (ƯỚC). Bản đầu ghi 1250 MB; cộng đúng các giới hạn ra 1312 nên nâng lên 1350.
- Cách tính chỗ cho một dự án nhỏ: dịch vụ 20 đến 40 MB nếu viết bằng Go, 120 đến 160 MB nếu bằng Java; thêm 10 đến 30 MB cho phần Postgres nó dùng (ƯỚC). Dự án Node: khoảng 90 MB (ĐO mẫu nhỏ).
- Trước khi thêm dự án mới, điền bảng này trong PR và chờ chủ dự án duyệt: tên dự án; RAM dự kiến và là ĐO hay ƯỚC; `mem_limit`; cổng; tên database và tài khoản; cách sao lưu; ai chịu trách nhiệm.
- RAM khả dụng phải còn từ **400 MB** trở lên sau khi dự án mới chạy ổn (ƯỚC, quy ước an toàn). Dưới **300 MB** phải báo chủ dự án. Dưới **250 MB** script triển khai của adh từ chối chạy (đã có sẵn).
- Mỗi lần thêm dự án, đo lại bằng lệnh chỉ đọc: `free -m`, `docker stats --no-stream`, `ps -eo rss,comm --sort=-rss | head`. Ghi số vào PR.

## 4. Cổng và Caddy

- Mọi dịch vụ chỉ nghe ở `127.0.0.1`, không mở cổng ra ngoài. Ra Internet qua Caddy (hiện adh ở `https://adh.43-134-105-89.sslip.io`, tên miền tạm).
- Cổng đã dùng: adh app `127.0.0.1:8081` (có sẵn). Đề xuất: hub `8082`, dự án mới dùng `8083` trở đi, ghi vào bảng ở cuối file này (ĐỀ XUẤT, chưa cấu hình).
- Nếu chủ dự án duyệt Cloudflare Tunnel, `cloudflared` thay Caddy (ƯỚC 25 đến 40 MB). Chưa được duyệt thì giữ Caddy.
- Không đổi cấu hình Caddy của adh khi chưa được duyệt. Thêm một địa chỉ mới cho dự án mới là một việc ghi lên server, cần duyệt riêng.

## 5. Postgres dùng chung

**Ngân sách kết nối (`max_connections=20`).** Con số dưới đây là ƯỚC từ cấu hình, chưa đo lúc chạy; đo thật bằng `infra/db-roles-setup.sh --check` của adh.

| Ai | Kết nối tối đa | Ghi chú |
|---|---|---|
| adh app | 10 | kho kết nối mặc định của Spring (Hikari) là 10, giữ sẵn cả 10; tài khoản `adh_app` giới hạn 14 |
| `analytics_ro` (phân tích, chỉ đọc) | 3 | giới hạn của tài khoản |
| sao lưu (`pg_dump`) | 1 | lúc chạy |
| Flyway của adh lúc khởi động | 1 | rồi đóng |
| **Cộng adh** | **khoảng 15 / 20** | còn khoảng 5 |
| hub (kho kết nối 4) | 4 | chưa triển khai |
| **Cộng sau khi thêm hub** | **khoảng 19 / 20** | chỉ còn 1 cho người quản trị: **quá sát** |

Quy tắc "4 kết nối mỗi dự án" bên dưới adh chưa theo kịp (adh giữ 10). Trước khi triển khai hub phải chọn MỘT trong hai cách (chưa quyết, cần chủ dự án duyệt): (a) hạ kho kết nối của adh xuống khoảng 6 (một PR nhỏ của adh, cần xem lại tải khi gửi tin), hoặc (b) nâng `max_connections` lên khoảng 30 (mỗi kết nối nhàn rỗi tốn vài MB, ƯỚC, chưa đo trên máy 2 GB).

- Một cluster, một container. Mỗi dự án **một database riêng và một tài khoản riêng**, không cấp quyền cho `PUBLIC`.
- Mỗi tài khoản có `CONNECTION LIMIT 4`; ứng dụng đặt kho kết nối tối đa 4 (hub đã đặt trong `application.yml`). Tổng 4 kết nối mỗi dự án nhân số dự án phải nhỏ hơn 20 trừ 4 kết nối để dành cho quản trị và sao lưu. Quá 4 dự án thì dùng PgBouncer thay vì tăng `max_connections` (ƯỚC, chưa đo RAM của PgBouncer).
- Đặt `statement_timeout` và `idle_in_transaction_session_timeout` riêng cho từng tài khoản.
- Hai loại tài khoản mỗi dự án: một tài khoản chạy migration (sửa được bảng) và một tài khoản chạy ứng dụng (chỉ đọc ghi bảng). **adh (20/12/2026):** đã có mã và hướng dẫn cho tài khoản ứng dụng `adh_app` (PR nexagnet/adh#328; `infra/db/roles.sql`), CHƯA bật trên máy chủ: bật bằng `infra/db-roles-setup.sh --init` rồi tạo lại container, xem RUNBOOK adh mục B.5d. Tài khoản migration của adh vẫn là `crm` (siêu người dùng của container); biến nó thành không-siêu-người-dùng cần đổi chủ mọi bảng, để sau. Dự án mới (hub) làm đúng hai tài khoản ngay từ đầu. Dự án cần phân tích dữ liệu thì tạo tài khoản chỉ đọc theo mẫu `analytics_ro` của adh: chỉ đọc các cột được phép.
- Không đọc bảng của dự án khác. Cần dùng chung dữ liệu thì qua một view hoặc một API có chủ đích.
- Mỗi dự án có thư mục migration và lịch sử riêng (Flyway). Không đổi tên migration đã gộp.
- Nâng phiên bản Postgres làm một lần cho mọi dự án, nên báo trước mọi dự án.
- Điểm yếu phải chấp nhận: Postgres hỏng thì mọi dự án cùng hỏng; một truy vấn nặng vẫn làm chậm dự án khác dù đã có giới hạn. Dự án có dữ liệu rất lớn hay ghi rất nhiều thì tách Postgres riêng.
- Tạo database và tài khoản cho dự án mới là việc ghi lên server: cần chủ dự án duyệt từng việc.

## 6. Giới hạn container

Mỗi dịch vụ trong `docker-compose` phải có: `mem_limit`, `cpus` (đề xuất 0,5; riêng dịch vụ Java và Postgres của adh đặt 1,0 vì Java cần dư một nhân lúc khởi động và chạy migration, và chưa có số đo CPU thật; adh đã có `cpus` ở PR nexagnet/adh#328, chưa áp trên máy chủ), `restart: unless-stopped`, chạy bằng người dùng thường (không root), ghi log có giới hạn kích thước (đề xuất `max-size 10m`, `max-file 3`), cổng chỉ nghe `127.0.0.1`.

Dịch vụ Java phải có heap tối đa rõ ràng. Mẫu của hub: `-Xms32m -Xmx128m -XX:+UseSerialGC -XX:MaxMetaspaceSize=96m -Xss512k -XX:+ExitOnOutOfMemoryError`, `mem_limit` 256m (ƯỚC, chưa đo trên VPS).

## 7. Sao lưu

- adh: sao lưu cơ sở dữ liệu mỗi ngày 03:17 vào `/var/backups/adh/`, và trước mỗi lần triển khai (đã có). File chứa dữ liệu khách thật, không bao giờ đưa lên git.
- Chưa có bản sao lưu nằm **ngoài** máy chủ. Kế hoạch: sao lưu mã hóa lên Cloudflare R2, khóa do chủ dự án giữ. Chờ chủ dự án duyệt (mục 4 trong tài liệu kiến trúc), chưa làm.
- Mỗi dự án mới: `pg_dump` riêng database của mình, nén và mã hóa; một bản `pg_dumpall` chỉ phần tài khoản. Mỗi tháng thử khôi phục một dự án vào database tạm.
- Lùi ảnh Docker không lùi migration. Muốn quay hẳn thì khôi phục từ file sao lưu bằng tay.

## 8. Triển khai

- adh: ảnh Docker build bằng GitHub Actions, kéo từ `ghcr.io/nexagnet`; cron kiểm 10 phút một lần chỉ triển khai khi CI của đúng commit xanh, ảnh có, RAM trống đủ (từ 250 MB) và bản đang chạy khỏe. Muốn dừng: `./auto-deploy.sh pause` (rồi `resume`).
- Dự án mới: dùng cùng cách (CI build ảnh lên ghcr, máy chủ chỉ kéo ảnh), mỗi dự án một thư mục và một tên dự án compose riêng. Không build trên VPS (không đủ RAM).
- Không triển khai trong khung giờ adh gửi tin (08:00 đến 22:00) trừ khi gấp; không khởi động lại container adh khi không cần.
- Trước khi thao tác trên máy chủ: xác nhận đúng máy bằng `curl ifconfig.me`; sao lưu trước khi sửa cấu hình.
- Mọi việc ghi lên server hoặc Cloudflare cần chủ dự án duyệt **từng việc**. Duyệt cho việc này không có nghĩa là duyệt cho việc khác.

## 9. Những điều cấm

- **Không đụng `legal-office`** và máy MatBao ngoài đúng thư mục bộ nối adh (ở đó, chỉ sửa container và compose của bộ nối adh, sao lưu trước).
- **Không chạy phiên Claude hay Codex (remote hay không) trên VPS.** Chủ dự án nói sẽ gỡ các phiên remote đang có (20/12).
- Không thêm Redis, RabbitMQ, Chatwoot hay dịch vụ nặng khác; hàng đợi dùng Postgres.
- Không chạy container không có `mem_limit`; không dùng `docker system prune` hay xóa volume khi chưa được duyệt.
- Không đăng nhập root qua SSH. Không đưa mật khẩu, khóa SSH, token, mã tài khoản Zalo, số điện thoại hay dữ liệu khách thật vào repo, log hay PR.
- Không đổi hạn mức gửi tin, khoảng nghỉ, khung giờ, cầu dao của adh. Không né phát hiện của nền tảng (giả vân tay, xoay tài khoản hay proxy, ngẫu nhiên hóa để giống người), không giải captcha.
- Không tự động xóa số điện thoại của khách.

## 10. Bảng cổng và dự án (cập nhật khi thêm)

| Dự án | Cổng | RAM dự kiến | Loại số | `mem_limit` | Database | Trạng thái |
|---|---|---|---|---|---|---|
| adh app | 8081 | 202 MB | ĐO 20/12 | 512m, `cpus` 1,0 (đã có mã, chưa áp) | crm; tài khoản `crm` (migration) và `adh_app` (ứng dụng, chưa bật) | đang chạy |
| Postgres dùng chung | nội bộ | 77 MB | ĐO 20/12 | 256m | (nhiều) | đang chạy |
| Bộ nối Zalo 1 | nội bộ | 45 MB | ĐO 20/12 | 160m | không | đang chạy |
| hub | 8082 | 120 đến 160 MB | ƯỚC | 256m, `cpus` 1,0 | hub; tài khoản `hub_migrate` (migration) và `hub_app` (ứng dụng) | có gói cài ([TRIEN-KHAI.md](TRIEN-KHAI.md)), chưa triển khai |

Hết.
