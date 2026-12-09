package com.concert.ticketing.outbox;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * FOR UPDATE SKIP LOCKED (MySQL 8+):
     * 다른 인스턴스의 릴레이가 이미 잠근 행은 기다리지 않고 건너뛴다.
     * → 릴레이를 여러 대 띄워도 같은 이벤트를 동시에 집어 가지 않고, 서로를 막지도 않는다.
     * idx_outbox_status_id (status, id) 덕분에 PENDING 만 id 순으로 바로 찾는다.
     */
    @Query(value = """
            select * from outbox_event
             where status = 'PENDING'
             order by id
             limit :limit
             for update skip locked
            """, nativeQuery = true)
    List<OutboxEvent> lockPendingBatch(@Param("limit") int limit);

    long countByStatus(OutboxEvent.Status status);
}
