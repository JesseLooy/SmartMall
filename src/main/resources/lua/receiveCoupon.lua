-- KEYS[1] = couponKey
-- Hash:
-- stock -> 库存
-- limit -> 每人限制数量
--
-- KEYS[2] = receiveKey
-- value:
-- 当前用户已经领取数量


local couponKey = KEYS[1]
local receiveKey = KEYS[2]


-- 1. 获取限制数量
local limit =
    tonumber(
        redis.call(
            'HGET',
            couponKey,
            'limit'
        )
    )


if not limit then
    return 3
end


-- 2. 获取当前用户已经领取数量
local received =
    redis.call(
        'GET',
        receiveKey
    )


if not received then
    received = 0
else
    received = tonumber(received)
end


-- 3. 判断个人领取限制
if received >= limit then
    return 1
end


-- 4. 获取库存
local stock =
    tonumber(
        redis.call(
            'HGET',
            couponKey,
            'stock'
        )
    )


if not stock or stock <= 0 then
    return 2
end


-- 5. 扣库存
redis.call(
    'HINCRBY',
    couponKey,
    'stock',
    -1
)


-- 6. 当前用户领取数量 +1
redis.call(
    'INCR',
    receiveKey
)


return 0