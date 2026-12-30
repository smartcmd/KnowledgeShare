-- ARGV[1] = reset or apply. Each group is user id, kind, version, state.
-- Counts are a 4 byte signature + two big-endian unsigned 32-bit integers.
local root=KEYS[1]
local counts=root..'counts'
local shards=root..'shards'
local versions=root..'versions'
local reset=ARGV[1]=='reset'
if reset then
  for _,key in ipairs(redis.call('SMEMBERS',shards)) do redis.call('DEL',key) end
  redis.call('DEL',shards,counts,versions)
  redis.call('HSET',versions,'ready','1')
elseif redis.call('HEXISTS',versions,'ready')==0 then return {-1,-1} end
local packed=redis.call('TYPE',counts).ok=='string' and redis.call('GET',counts)
local rebuild=not packed or #packed~=12 or string.sub(packed,1,4)~='GH01'
local sums={0,0}
if not rebuild then
  sums=redis.call('BITFIELD',counts,'GET','u32',32,'GET','u32',64)
end
for _,key in ipairs(redis.call('SMEMBERS',shards)) do
  if redis.call('EXISTS',key)==0 then return {-1,-1} end
  if rebuild then
    local k=string.find(key,':like:') and 1 or 2
    sums[k]=sums[k]+redis.call('BITCOUNT',key)
  end
end
for i=2,#ARGV,4 do
  local id=tonumber(ARGV[i])
  local kind=ARGV[i+1]
  local ver=tonumber(ARGV[i+2])
  local state=tonumber(ARGV[i+3])
  local field=kind..':'..ARGV[i]
  if ver>tonumber(redis.call('HGET',versions,field) or '0') then
    local key=root..kind..':'..math.floor(id/8192)
    redis.call('SADD',shards,key)
    local old=redis.call('SETBIT',key,id%8192,state)
    redis.call('HSET',versions,field,ARGV[i+2])
    local k=kind=='like' and 1 or 2
    sums[k]=sums[k]+state-old
  end
end
if rebuild or #ARGV>1 then
  redis.call('SET',counts,'GH01')
  redis.call('BITFIELD',counts,'SET','u32',32,sums[1],'SET','u32',64,sums[2])
end
return sums
