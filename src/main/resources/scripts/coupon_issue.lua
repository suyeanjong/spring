-- 선착순 쿠폰 발급 (중복 확인 + 수량 확인 + 발급을 하나의 원자 연산으로)
-- KEYS[1] = 발급자 집합 키, ARGV[1] = 회원 ID, ARGV[2] = 총 수량
-- 반환: 1 = 발급 성공, 0 = 소진, -1 = 이미 발급받음
if redis.call('SISMEMBER', KEYS[1], ARGV[1]) == 1 then
    return -1
end
if redis.call('SCARD', KEYS[1]) >= tonumber(ARGV[2]) then
    return 0
end
redis.call('SADD', KEYS[1], ARGV[1])
return 1
