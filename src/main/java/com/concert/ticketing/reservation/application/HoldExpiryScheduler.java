package com.concert.ticketing.reservation.application;

import com.concert.ticketing.global.redis.RedisDistributedLock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 결제하지 않고 떠난 사용자의 좌석을 주기적으로 풀어준다.
 * 좌석 점유 로직(Seat.isHoldable)도 만료된 HELD 를 빈 좌석으로 취급하므로,
 * 이 배치가 조금 늦어도 정합성은 깨지지 않는다 — 배치는 "보이는 상태" 를 정리하는 역할.
 */
@Component
public class HoldExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryScheduler.class);

    private final SeatHoldTxService txService;
    private final RedisDistributedLock lock;

    public HoldExpiryScheduler(SeatHoldTxService txService, RedisDistributedLock lock) {
        this.txService = txService;
        this.lock = lock;
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void expire() {
        try {
            lock.runIfAcquired("scheduler:hold-expiry", Duration.ofSeconds(30), () -> {
                int released = txService.expireHolds();
                if (released > 0) {
                    log.info("released {} expired seat holds", released);
                }
            });
        } catch (RuntimeException e) {
            log.warn("hold expiry failed: {}", e.getMessage());
        }
    }
}
