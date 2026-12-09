package com.concert.ticketing.queue;

import com.concert.ticketing.global.metrics.TicketingMetrics;
import com.concert.ticketing.global.redis.RedisDistributedLock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 1초마다 공연별로 N명씩 입장시킨다.
 * 서버가 여러 대면 각자 스케줄러가 돌기 때문에, 분산 락으로 한 대만 실행되게 해서 입장 속도를 정확히 지킨다.
 */
@Component
@ConditionalOnProperty(prefix = "ticketing.queue", name = "scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class QueueAdmitScheduler {

    private static final Logger log = LoggerFactory.getLogger(QueueAdmitScheduler.class);

    private final WaitingQueueService queueService;
    private final RedisDistributedLock lock;
    private final TicketingMetrics metrics;

    public QueueAdmitScheduler(WaitingQueueService queueService, RedisDistributedLock lock, TicketingMetrics metrics) {
        this.queueService = queueService;
        this.lock = lock;
        this.metrics = metrics;
    }

    @Scheduled(fixedRate = 1000)
    public void admit() {
        try {
            lock.runIfAcquired("scheduler:queue-admit", Duration.ofMillis(900), () -> {
                for (String id : queueService.concertsWithQueue()) {
                    Long concertId = Long.valueOf(id);
                    long admitted = queueService.admit(concertId);
                    metrics.queueWaiting(concertId, queueService.waitingSize(concertId));
                    if (admitted > 0) {
                        log.debug("concert={} admitted={}", concertId, admitted);
                    }
                }
            });
        } catch (RuntimeException e) {
            // 스케줄러 예외가 밖으로 새면 다음 실행에는 영향이 없지만 로그로 남긴다
            log.warn("queue admit failed: {}", e.getMessage());
        }
    }
}
