package com.concert.ticketing.global.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.concert.ticketing.support.IntegrationTestSupport;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisDistributedLockIT extends IntegrationTestSupport {

    @Autowired RedisDistributedLock lock;
    @Autowired StringRedisTemplate redis;

    @Test
    void 락_구간에는_한_번에_한_스레드만_들어간다() throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger maxInside = new AtomicInteger();
        AtomicInteger completed = new AtomicInteger();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 30; i++) {
                executor.submit(() -> lock.executeWithLock("test:mutex", Duration.ofSeconds(10), Duration.ofSeconds(5),
                        () -> {
                            int now = inside.incrementAndGet();
                            maxInside.accumulateAndGet(now, Math::max);
                            sleep(5);
                            inside.decrementAndGet();
                            return completed.incrementAndGet();
                        }));
            }
        }

        assertThat(maxInside.get()).isEqualTo(1);
        assertThat(completed.get()).isEqualTo(30);
        assertThat(redis.hasKey("lock:test:mutex")).isFalse();
    }

    @Test
    void 남의_락은_해제하지_못한다() {
        redis.opsForValue().set("lock:test:foreign", "someone-else", Duration.ofSeconds(30));

        boolean ran = lock.runIfAcquired("test:foreign", Duration.ofSeconds(5), () -> { });

        assertThat(ran).isFalse();
        assertThat(redis.opsForValue().get("lock:test:foreign")).isEqualTo("someone-else");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
