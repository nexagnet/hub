-- Tên người nhận trên đơn (adh, customer.name), để riêng với display_name là tên nền tảng báo. Chỉ infra/sync-names.sh ghi.
ALTER TABLE identity ADD COLUMN order_name text;
