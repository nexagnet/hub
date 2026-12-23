# Bộ đệm webhook

Worker Cloudflare nhận tin từ nền tảng, ghi vào D1 rồi mới trả "đã nhận", sau đó chuyển về hub. VPS tắt thì tin nằm chờ và được chuyển lại mỗi phút. Hub chống trùng theo mã tin nên gửi lại không nhân đôi.

- Chỉ nhận **tin chữ** trong **cuộc trò chuyện riêng** của người thật. Nhóm, ảnh, nhãn dán, ghi âm, tin sửa bị bỏ qua (mục 12 chưa duyệt).
- **Không gửi gì** cho khách.
- Nội dung tin chỉ nằm ở D1 tới khi hub nhận xong, tối đa 7 ngày (`TTL_DAYS`). Nhật ký không có nội dung, tên hay mã người.
- Zalo không đi đường này: bộ nối Zalo tự giữ tin và tự gửi lại.

## Cài đặt (làm một lần)

Cần bot Telegram do chủ dự án tạo với @BotFather. Mã bot (token) chỉ dùng ở bước 5, không đưa vào repo hay Worker.

1. `npm test`
2. `wrangler d1 create hub-webhook-buffer`, điền `database_id` vào bản `wrangler.toml` trên máy triển khai, rồi `wrangler d1 migrations apply hub-webhook-buffer --remote`
3. Trên máy chủ hub: `./deploy.sh account telegram-1 "Telegram"`
4. `wrangler deploy`, rồi đặt hai bí mật:
   - `wrangler secret put HUB_INGEST_SECRET`: cùng giá trị với `HUB_INGEST_SECRET` của hub.
   - `wrangler secret put TELEGRAM_BOTS`: JSON `{"telegram-1":"<chuỗi ngẫu nhiên>"}`; chuỗi dài 24 đến 256 ký tự, chỉ gồm chữ, số, `_`, `-` (tạo bằng `openssl rand -hex 32`).
5. Gọi `setWebhook` của Telegram với `url` = `https://<địa chỉ Worker>/telegram/telegram-1`, `secret_token` = chuỗi ở bước 4, `allowed_updates` = `["message"]`.
6. Nhắn thử cho bot, xem tin hiện ở Hộp thư. Thử tắt hub vài phút, nhắn tiếp, bật lại: tin phải tự về trong khoảng một phút.

Hub chưa khai báo tài khoản hoặc sai bí mật thì tin nằm chờ, xem bằng `wrangler tail`.
