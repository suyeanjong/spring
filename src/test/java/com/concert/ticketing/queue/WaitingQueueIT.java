package com.concert.ticketing.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.concert.ticketing.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class WaitingQueueIT extends IntegrationTestSupport {

    private static final long CONCERT_ID = 9_001L;   // 다른 테스트와 겹치지 않는 가상 공연 ID

    @Autowired WaitingQueueService queueService;

    @Test
    void 먼저_줄_선_순서대로_순번을_받고_입장_처리되면_ACTIVE_가_된다() {
        QueueStatus a = queueService.enter(CONCERT_ID, 1L);
        QueueStatus b = queueService.enter(CONCERT_ID, 2L);
        QueueStatus aAgain = queueService.enter(CONCERT_ID, 1L);   // 새로고침해도 순번 유지

        assertThat(a.state()).isEqualTo(QueueStatus.State.WAITING);
        assertThat(a.position()).isEqualTo(1L);
        assertThat(b.position()).isEqualTo(2L);
        assertThat(aAgain.position()).isEqualTo(1L);

        queueService.admit(CONCERT_ID);

        assertThat(queueService.status(CONCERT_ID, 1L).state()).isEqualTo(QueueStatus.State.ACTIVE);
        assertThat(queueService.status(CONCERT_ID, 2L).state()).isEqualTo(QueueStatus.State.ACTIVE);
        assertThat(queueService.status(CONCERT_ID, 3L).state()).isEqualTo(QueueStatus.State.NOT_IN_QUEUE);
        assertThat(queueService.waitingSize(CONCERT_ID)).isZero();
    }
}
