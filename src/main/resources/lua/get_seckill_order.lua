-- KEYS[1] = seckill:order:{seckillProductId}:{userId}

-- 1. 查询订单对应的 Redis Key
local orderKey = redis.call('GET', KEYS[1])

if not orderKey then
    return nil
end

-- 2. 根据 orderKey 查询订单 JSON
local orderJson = redis.call('GET', orderKey)

if not orderJson then
    return nil
end

-- 3. 返回订单 JSON
return orderJson