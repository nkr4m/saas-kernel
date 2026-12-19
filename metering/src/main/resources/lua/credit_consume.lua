-- KEYS[1] = credit:wallet:{tenantId}
-- ARGV[1] = cost (positive integer)
-- Returns: { code, balance } where code: 1 = allowed, 0 = insufficient, -1 = wallet missing

local raw_balance = redis.call('GET', KEYS[1])
if not raw_balance then
    return { -1, 0 }
end

local balance = tonumber(raw_balance)
local cost = tonumber(ARGV[1])

if balance < cost then
    return { 0, balance }
end

local next_balance = redis.call('DECRBY', KEYS[1], cost)
return { 1, next_balance }