package com.tearoom.service;

import com.tearoom.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;

/**
 * 基于 Redis 的包厢占位锁。
 * 同一包厢的下单 / 续时 / 换厢操作先抢占 Redis 锁，避免并发请求同时进入冲突校验；
 * 数据库 t_booking_slot 的唯一约束仍作为最终兜底。
 */
@Service
@RequiredArgsConstructor
public class SeatLockService {
    private final StringRedisTemplate redis;
    private static final String PREFIX = "tea:seat:lock:room:";
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end", Long.class);

    public String key(Long roomId) {
        return PREFIX + roomId;
    }

    /**
     * 按包厢编号从小到大依次加锁（避免多包厢加锁死锁），执行结束后只释放自己持有的锁。
     */
    public <T> T execute(Collection<Long> roomIds, long ttlMillis, java.util.function.Supplier<T> action) {
        List<Long> ids = new ArrayList<>(new TreeSet<>(roomIds));
        List<String> tokens = new ArrayList<>();
        try {
            for (Long roomId : ids) {
                String token = UUID.randomUUID().toString();
                Boolean ok;
                try {
                    ok = redis.opsForValue().setIfAbsent(key(roomId), token, Duration.ofMillis(ttlMillis));
                } catch (Exception e) {
                    throw new BizException(503, "占位锁服务不可用：无法连接 Redis，请确认 Redis 已启动（localhost:6379）");
                }
                if (!Boolean.TRUE.equals(ok)) {
                    throw new BizException(409, "该包厢当前有其他订单正在处理，请稍后重试");
                }
                tokens.add(token);
            }
            return action.get();
        } finally {
            for (int i = 0; i < tokens.size(); i++) {
                try {
                    redis.execute(UNLOCK_SCRIPT, Collections.singletonList(key(ids.get(i))), tokens.get(i));
                } catch (Exception ignored) {
                }
            }
        }
    }
}
