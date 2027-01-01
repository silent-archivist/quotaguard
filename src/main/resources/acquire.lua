-- One sorted set per quota. Redis serializes the entire decision.
local key, guard = KEYS[1], KEYS[2]
local limit = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
-- The guard survives idle expiry. A new Redis process may have restored stale data.
local run = string.match(redis.call('INFO', 'server'), 'run_id:(%w+)')
if not run then
    return redis.error_reply('Unknown Redis process')
end
local meta = redis.call('HMGET', guard, 'run', 'limit', 'window', 'ready', 'last', 'count')
local ready, last, expected = tonumber(meta[4]), tonumber(meta[5]), tonumber(meta[6])
if meta[2] and (meta[2] ~= ARGV[1] or meta[3] ~= ARGV[2]) then
    return redis.error_reply('Quota policy mismatch')
end
if last and now < last then
    return redis.error_reply('Quota clock moved backwards')
end

local function quarantine()
    -- No replica can grant during this window. Subsequent checks do not extend it.
    redis.call('HSET', guard, 'run', run, 'limit', ARGV[1], 'window', ARGV[2],
        'ready', now + window, 'last', now, 'count', 0)
    return redis.error_reply('Quota history unavailable')
end

if meta[1] ~= run or not ready or not last or not expected then
    return quarantine()
end
if now < ready then
    return redis.error_reply('Quota recovery in progress')
end
-- Check before pruning. Idle expiry is safe once the newest grant has expired.
if now - last < window and redis.call('ZCARD', key) < expected then
    return quarantine()
end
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
redis.call('HSET', guard, 'last', now, 'count', count + 1)
redis.call('PEXPIRE', key, window)
return {1, limit - count - 1, 0}
