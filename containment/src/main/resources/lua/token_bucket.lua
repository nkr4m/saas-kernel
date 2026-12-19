-- KEYS[1] = bucket key (e.g. "rl:tenant_acme")
-- ARGV[1] = bucket capacity (max burst tokens)
-- ARGV[2] = refill rate (tokens per second)
-- ARGV[3] = requested cost (tokens for this request)

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_per_sec = tonumber(ARGV[2])
local cost = tonumber(ARGV[3])

local t = redis.call('TIME')
local now_ms = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

local bucket = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(bucket[1])
local last_ts = tonumber(bucket[2])

if tokens == nil or last_ts == nil then
    tokens = capacity
    last_ts = now_ms
end

local elapsed_ms = math.max(0, now_ms - last_ts)
local refilled = (elapsed_ms / 1000.0) * refill_per_sec
tokens = math.min(capacity, tokens + refilled)

local allowed = 0
local retry_after_ms = 0

if tokens >= cost then
    tokens = tokens - cost
    allowed = 1
else
    local deficit = cost - tokens
    if refill_per_sec > 0 then
        retry_after_ms = math.ceil((deficit / refill_per_sec) * 1000.0)
    else
        retry_after_ms = 60000
    end
end

local ttl_sec = 60
if refill_per_sec > 0 then
    ttl_sec = math.max(60, math.ceil((capacity / refill_per_sec) * 2))
end

redis.call('HSET', key, 'tokens', string.format('%.4f', tokens), 'ts', tostring(now_ms))
redis.call('EXPIRE', key, ttl_sec)

return { allowed, math.floor(tokens), retry_after_ms }