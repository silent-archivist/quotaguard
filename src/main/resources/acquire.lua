-- One sorted set per quota. Redis serializes the entire decision.
local key = KEYS[1]
local limit = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local newest = redis.call('ZRANGE', key, -1, -1, 'WITHSCORES')
if newest[2] and tonumber(newest[2]) > now then
    return redis.error_reply('Quota clock moved backwards')
end

redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
local count = redis.call('ZCARD', key)
if count >= limit then
    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
    return {0, 0, window - (now - tonumber(oldest[2]))}
end

-- A timestamp alone would collapse grants made in the same millisecond.
if redis.call('ZADD', key, 'NX', now, ARGV[3]) ~= 1 then
    return redis.error_reply('Duplicate grant identifier')
end
redis.call('PEXPIRE', key, window)
return {1, limit - count - 1, 0}
