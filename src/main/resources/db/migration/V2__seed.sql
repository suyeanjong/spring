-- 데모용 데이터: 공연 1개, 좌석 500석(VIP 100 / R 400), 선착순 쿠폰 100장
INSERT INTO concert (id, title, venue, starts_at, open_at, created_at)
VALUES (1, 'CS Live Tour 2027', 'Olympic Hall', '2027-03-01 19:00:00', '2026-12-01 20:00:00', NOW(6));

-- 재귀 CTE로 1~500 번호 생성 (MySQL 8+)
INSERT INTO seat (concert_id, seat_no, grade, price, status, version)
WITH RECURSIVE n AS (
    SELECT 1 AS i
    UNION ALL
    SELECT i + 1 FROM n WHERE i < 500
)
SELECT 1,
       CONCAT(IF(i <= 100, 'V', 'R'), LPAD(i, 3, '0')),
       IF(i <= 100, 'VIP', 'R'),
       IF(i <= 100, 165000, 132000),
       'AVAILABLE',
       0
FROM n;

INSERT INTO coupon (id, name, discount, total_quantity, created_at)
VALUES (1, '오픈 기념 선착순 1만원 할인', 10000, 100, NOW(6));
