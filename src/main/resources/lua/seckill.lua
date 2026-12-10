-- KEYS: 秒杀商品、用户订单映射、待支付订单、待发消息 Stream
-- ARGV: 待支付订单 JSON、需要补写的商品快照（正常预热时为空）
-- 返回 {0} 成功、{1} 已结束、{2} 库存不足、{3} 商品不存在，
-- {4, 原订单 JSON} 已抢购、{5} 订单缺失、{6} 需要商品快照。

local productKey, userOrderKey, orderKey, streamKey = unpack(KEYS)

local existingOrderKey = redis.call('GET', userOrderKey)
if existingOrderKey then
    local existingOrder = redis.call('GET', existingOrderKey)
    if existingOrder then
        return {4, existingOrder}
    end
    return {5}
end

local values = redis.call('HMGET', productKey, 'stock', 'expireTime')
local stock, expireTime = tonumber(values[1]), tonumber(values[2])
if not stock or not expireTime then
    return {3}
end

local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
if now >= expireTime then
    return {1}
end
if stock <= 0 then
    return {2}
end
if ARGV[1] == '' then
    return {6}
end
if redis.call('EXISTS', orderKey) == 1 then
    return redis.error_reply('ERR seckill order key already exists')
end
if ARGV[2] ~= '' then
    redis.call('HSETNX', productKey, 'checkoutProduct', ARGV[2])
end

-- Lua 运行出错时，Redis 会保留已经成功的写入。
redis.call('HINCRBY', productKey, 'stock', -1)
local orderWrite = redis.pcall('SET', orderKey, ARGV[1])
if orderWrite.err then
    redis.call('HINCRBY', productKey, 'stock', 1)
    return orderWrite
end

local mappingWrite = redis.pcall('SET', userOrderKey, orderKey)
if mappingWrite.err then
    redis.call('DEL', orderKey)
    redis.call('HINCRBY', productKey, 'stock', 1)
    return mappingWrite
end

local message = redis.pcall('XADD', streamKey, '*', 'orderKey', orderKey, 'mappingKey', userOrderKey)
if type(message) == 'table' and message.err then
    redis.call('DEL', orderKey, userOrderKey)
    redis.call('HINCRBY', productKey, 'stock', 1)
    return message
end

return {0}
