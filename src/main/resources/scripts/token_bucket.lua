-- 토큰 버킷 레이트 리미터
-- KEYS[1] = 버킷 키
-- ARGV[1] = 버킷 용량, ARGV[2] = 초당 보충량, ARGV[3] = 이번 요청이 소비할 토큰 수
-- 반환: {허용 여부(1/0), 남은 토큰(내림)}
local capacity = tonumber(ARGV[1])
local rate = tonumber(ARGV[2])
local requested = tonumber(ARGV[3])

-- 앱 서버마다 시계가 다를 수 있으므로 Redis 서버 시각 하나만 기준으로 삼는다
local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(data[1])
local ts = tonumber(data[2])
if tokens == nil then
    tokens = capacity
    ts = now
end

local elapsed = math.max(0, now - ts)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)

local allowed = 0
if tokens >= requested then
    tokens = tokens - requested
    allowed = 1
end

redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now))
-- 버킷이 가득 찰 시간이 지나면 키가 필요 없으므로 만료시켜 메모리를 회수
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / rate * 1000) + 1000)
return { allowed, math.floor(tokens) }
