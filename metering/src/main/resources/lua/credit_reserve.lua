-- KEYS[1] = credit:wallet:{tenantId}
-- KEYS[2] = credit:res:{tenantId}:{reservationId}
-- ARGV[1] = reserve amount (positive integer)
-- ARGV[2] = reservation TTL (seconds)
-- Returns: { code, balance, reserved } where:
--   1 = reserved, 2 = already reserved (idempotent), 0 = insufficient, -1 = wallet missing

if redis.call('EXISTS', KEYS[2]) == 1 then
    local prev = tonumber(redis.call('HGET', KEYS[2], 'reserved') or '0')
    local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
    return { 2, cur, prev }
end

local raw_balance = redis.call('GET', KEYS[1])
if not raw_balance then
    return { -1, 0, 0 }
end

local balance = tonumber(raw_balance)
local amount = tonumber(ARGV[1])

if balance < amount then
    return { 0, balance, 0 }
end

local next_balance = redis.call('DECRBY', KEYS[1], amount)
redis.call('HSET', KEYS[2], 'reserved', tostring(amount), 'status', 'OPEN')
redis.call('EXPIRE', KEYS[2], tonumber(ARGV[2]))
return { 1, next_balance, amount }