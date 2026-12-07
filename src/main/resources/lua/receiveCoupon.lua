-- KEYS: coupon stock hash, outbox stream
-- ARGV: couponId, userId, requestId, proposed userCouponId, previously issued count (or empty)
local stockKey, streamKey = KEYS[1], KEYS[2]
local userField = 'user:' .. ARGV[2]
local requestField = 'request:' .. ARGV[2] .. ':' .. ARGV[3]
if redis.call('HEXISTS', stockKey, requestField) == 1 then
    return 4
end

local coupon = redis.call('HMGET', stockKey, 'stock', 'limit', 'receiveEnd')
if not coupon[3] then
    return 3
end
local stock, limit, endAt = tonumber(coupon[1]), tonumber(coupon[2]), tonumber(coupon[3])
if not stock or not limit or not endAt or stock % 1 ~= 0 or limit % 1 ~= 0 then
    return redis.error_reply('ERR invalid coupon stock')
end

local requestedAt = redis.call('TIME')[1]
if tonumber(requestedAt) > endAt then
    return 6
end
if stock <= 0 then
    return 2
end

local previous = redis.call('HGET', stockKey, userField)
if not previous and ARGV[5] == '' then
    return 5
end
local received = tonumber(previous or ARGV[5])
if not received or received < 0 or received % 1 ~= 0 then
    return redis.error_reply('ERR invalid coupon user count')
end
if received >= limit then
    return 1
end

redis.call('HSET', stockKey, 'stock', stock - 1, userField, received + 1, requestField, ARGV[4])
local queued = redis.pcall('XADD', streamKey, '*',
    'couponId', ARGV[1], 'userId', ARGV[2], 'requestId', ARGV[3],
    'userCouponId', ARGV[4], 'requestedAt', requestedAt)

-- Redis does not roll back prior Lua writes when XADD returns an error.
if type(queued) == 'table' and queued.err then
    redis.call('HSET', stockKey, 'stock', coupon[1])
    if previous then
        redis.call('HSET', stockKey, userField, previous)
    else
        redis.call('HDEL', stockKey, userField)
    end
    redis.call('HDEL', stockKey, requestField)
    return queued
end
return 0
