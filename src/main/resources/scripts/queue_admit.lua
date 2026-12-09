-- 대기열 앞에서 N명을 꺼내 입장 토큰을 발급
-- KEYS[1] = 대기열 ZSET 키 (예: queue:{1}:waiting)
-- ARGV[1] = 입장 인원 N, ARGV[2] = 입장 토큰 TTL(초), ARGV[3] = 입장 토큰 키 접두사 (예: queue:{1}:active:)
-- 접두사에 같은 해시태그 {concertId}를 넣어 Redis Cluster에서도 같은 슬롯에 놓이게 한다.
local popped = redis.call('ZPOPMIN', KEYS[1], tonumber(ARGV[1]))
local admitted = 0
for i = 1, #popped, 2 do
    redis.call('SET', ARGV[3] .. popped[i], '1', 'EX', tonumber(ARGV[2]))
    admitted = admitted + 1
end
return admitted
