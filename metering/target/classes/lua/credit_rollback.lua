-- KEYS[1] = credit:wallet:{tenantId}
-- KEYS[2] = credit:rb:{tenantId}:{eventId}
-- ARGV[1] = cost to restore
-- ARGV[2] = idempotency key TTL (seconds)
-- Returns: { code, balance } where code: 1 = restored, 0 = already rolled back, -1 = wallet missing

if redis.call('EXISTS', KEYS[2]) == 1 then
    return { 0, tonumber(redis.call('GET', KEYS[1]) or '0') }
end

if redis.call('EXISTS', KEYS[1]) == 0 then
    return { -1, 0 }
end

local next_balance = redis.call('INCRBY', KEYS[1], tonumber(ARGV[1]))
redis.call('SET', KEYS[2], '1', 'EX', tonumber(ARGV[2]))
return { 1, next_balance }