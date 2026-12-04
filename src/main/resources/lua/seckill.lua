-- KEYS[1] = seckill:product:{seckillProductId}
-- KEYS[2] = seckill:order:{seckillProductId}:{userId}
--
-- ARGV[1] = orderKey，例如 order:20966...
--
-- 返回值：
-- 0 = 抢购成功
-- 1 = 秒杀已过期
-- 2 = 库存不足
-- 3 = 秒杀商品不存在 / 数据异常
-- 4 = 用户已经抢购过

local productKey = KEYS[1]
local userOrderKey = KEYS[2]

-- 一次获取库存和结束时间
local values = redis.call(
    'HMGET',
    productKey,
    'stock',
    'expireTime'
)

local stock = values[1]
local expireTime = values[2]

-- 商品缓存不存在
if not stock or not expireTime then
    return 3
end

stock = tonumber(stock)
expireTime = tonumber(expireTime)

-- Redis服务器当前时间
local time = redis.call('TIME')

local now =
    tonumber(time[1]) * 1000 +
    math.floor(tonumber(time[2]) / 1000)

-- 1. 判断活动是否过期
if now >= expireTime then
    return 1
end

-- 2. 判断用户是否已经抢购
if redis.call('EXISTS', userOrderKey) == 1 then
    return 4
end

-- 3. 判断库存
if stock <= 0 then
    return 2
end

-- 4. 扣库存
redis.call(
    'HINCRBY',
    productKey,
    'stock',
    -1
)

-- 5. 建立 用户+秒杀商品 -> orderKey 映射
redis.call(
    'SET',
    userOrderKey,
    ARGV[1]
)

return 0