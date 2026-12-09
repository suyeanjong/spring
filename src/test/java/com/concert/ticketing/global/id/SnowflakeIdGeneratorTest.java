package com.concert.ticketing.global.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class SnowflakeIdGeneratorTest {

    @Test
    void 여러_스레드가_동시에_만들어도_ID_가_겹치지_않는다() throws Exception {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(7, Clock.systemUTC());
        Set<Long> ids = ConcurrentHashMap.newKeySet();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int t = 0; t < 50; t++) {
                executor.submit(() -> {
                    for (int i = 0; i < 2_000; i++) {
                        ids.add(generator.nextId());
                    }
                });
            }
        }

        assertThat(ids).hasSize(100_000);
    }

    @Test
    void 나중에_만든_ID_가_항상_더_크고_노드_번호가_들어_있다() {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(42, Clock.systemUTC());
        long prev = generator.nextId();
        for (int i = 0; i < 10_000; i++) {
            long next = generator.nextId();
            assertThat(next).isGreaterThan(prev);
            prev = next;
        }
        assertThat(SnowflakeIdGenerator.nodeOf(prev)).isEqualTo(42);
        assertThat(SnowflakeIdGenerator.timestampOf(prev)).isBeforeOrEqualTo(java.time.Instant.now());
    }

    @Test
    void 노드_번호_범위를_벗어나면_거부한다() {
        assertThatThrownBy(() -> new SnowflakeIdGenerator(1024, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
