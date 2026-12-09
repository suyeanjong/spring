-- 외부에 노출되는 주문번호 (Snowflake ID). PG 호출 전에 미리 만들어 PG 에도 같은 번호를 넘긴다.
ALTER TABLE payment
    ADD COLUMN order_no BIGINT NULL AFTER id,
    ADD UNIQUE KEY uk_payment_order_no (order_no);
