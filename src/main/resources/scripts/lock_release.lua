-- 내가 잡은 락일 때만 지운다. GET과 DEL 사이에 다른 클라이언트가 끼어들 수 없도록 한 스크립트로 원자 실행.
-- KEYS[1] = 락 키, ARGV[1] = 획득 시 저장한 소유자 토큰
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
end
return 0
