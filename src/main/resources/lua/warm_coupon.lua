-- A second start or a concurrent request must not refill a preheated coupon.
if redis.call('EXISTS', KEYS[1]) == 1 then
    return 0
end
redis.call('HSET', KEYS[1], 'stock', ARGV[1], 'limit', ARGV[2], 'receiveEnd', ARGV[3])
redis.call('EXPIREAT', KEYS[1], tonumber(ARGV[3]) + 86400)
return 1
