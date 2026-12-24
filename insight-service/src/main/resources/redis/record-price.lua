-- Records one price event. Redis runs a script as a whole, so the keys never hold half of an event.
-- Kafka may deliver an event twice or late: a repeat changes nothing, a late one only fills the window.
-- Returns 1 when the event was used, 0 when it was ignored.
local latest, observations, prices, history, tracked = unpack(KEYS)
local ticker, price, observedAt, now, staleBefore, windowSize = unpack(ARGV)

local seenAt = observedAt
if observedAt == '' then
  if redis.call('EXISTS', observations) == 1 then
    return 0
  end
  seenAt = now
else
  if redis.call('ZADD', observations, 'NX', observedAt, observedAt) == 0 then
    return 0
  end
  redis.call('HSET', prices, observedAt, price)

  local tooOld = redis.call('ZRANGE', observations, 0, -(windowSize + 1))
  if #tooOld > 0 then
    redis.call('ZREM', observations, unpack(tooOld))
    redis.call('HDEL', prices, unpack(tooOld))
  end

  if redis.call('ZRANGE', observations, -1, -1)[1] ~= observedAt then
    return 1
  end
end

redis.call('SET', latest, price)
redis.call('LPUSH', history, price)
redis.call('LTRIM', history, 0, windowSize - 1)
redis.call('ZADD', tracked, seenAt, ticker)
redis.call('ZREMRANGEBYSCORE', tracked, '-inf', staleBefore)
return 1
