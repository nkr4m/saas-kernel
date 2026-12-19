-- KEYS[1] = credit:wallet:{tenantId}
-- KEYS[2] = credit:res:{tenantId}:{reservationId}
-- ARGV[1] = actual cost (0 for full refund, clamped to [0, reserved])
-- ARGV[2] = settled record TTL (seconds)
-- Returns: { code, balance, refunded } where:
--   1 = settled, 2 = already settled, -1 = reservation missing, -2 = settled but wallet missing

local status = redis.call('HGET', KEYS[2], 'status')
if not status then
    return { -1, tonumber(redis.call('GET', KEYS[1]) or '0'), 0 }
end

if status ~= 'OPEN' then
    return { 2, tonumber(redis.call('GET', KEYS[1]) or '0'), 0 }
end

local reserved = tonumber(redis.call('HGET', KEYS[2], 'reserved') or '0')
local actual = math.max(0, math.min(reserved, tonumber(ARGV[1])))
local refund = reserved - actual

local wallet_exists = redis.call('EXISTS', KEYS[1])
local next_balance = tonumber(redis.call('GET', KEYS[1]) or '0')
local code = 1

if refund > 0 then
    if wallet_exists == 1 then
        next_balance = redis.call('INCRBY', KEYS[1], refund)
    else
        code = -2
    end
end

redis.call('HSET', KEYS[2], 'status', 'SETTLED', 'actual', tostring(actual), 'refunded', tostring(refund))
redis.call('EXPIRE', KEYS[2], tonumber(ARGV[2]))
return { code, next_balance, refund }