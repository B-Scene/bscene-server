-- One atomic state machine per channel/room/user. Redis time prevents instance clock skew.
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local key = KEYS[1]
local mutedUntil = tonumber(redis.call('HGET', key, 'mutedUntil') or '0')
if mutedUntil > now then return {5, mutedUntil - now} end

local function reject(reason)
    -- Retain only the mute deadline; do not keep message content for the mute duration.
    redis.call('DEL', key)
    redis.call('HSET', key, 'mutedUntil', now + 600000)
    redis.call('PEXPIRE', key, 600000)
    return {reason, 600000}
end

local last = tonumber(redis.call('HGET', key, 'last') or '0')
if last > 0 and now - last < 1000 then return reject(1) end
local count = 0
for i = 1, 5 do
    local at = tonumber(redis.call('HGET', key, 'r' .. i) or '0')
    if at > 0 and now - at < 10000 then count = count + 1 end
end
if count >= 5 then return reject(1) end

if tonumber(ARGV[2]) >= 4 then
    for i = 1, 3 do
        local at = tonumber(redis.call('HGET', key, 't' .. i) or '0')
        local text = redis.call('HGET', key, 'c' .. i)
        if at > 0 and now - at < 30000 and text == ARGV[1] then return reject(2) end
    end
end
local contentReason = tonumber(ARGV[3])
if contentReason ~= 0 then return reject(contentReason) end

for i = 5, 2, -1 do
    redis.call('HSET', key, 'r' .. i, redis.call('HGET', key, 'r' .. (i - 1)) or '0')
end
for i = 3, 2, -1 do
    redis.call('HSET', key, 't' .. i, redis.call('HGET', key, 't' .. (i - 1)) or '0',
        'c' .. i, redis.call('HGET', key, 'c' .. (i - 1)) or '')
end
redis.call('HSET', key, 'last', now, 'r1', now, 't1', now, 'c1', ARGV[1])
redis.call('PEXPIRE', key, 30000)
return {0, 0}
