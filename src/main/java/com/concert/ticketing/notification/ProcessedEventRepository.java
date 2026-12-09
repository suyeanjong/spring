package com.concert.ticketing.notification;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 멱등 컨슈머의 "이미 처리했나?" 기록.
 * SELECT 로 확인한 뒤 INSERT 하면 두 컨슈머가 동시에 확인을 통과할 수 있다(Check-Then-Act).
 * 대신 PK(event_id, consumer) 에 바로 INSERT 를 시도하고 영향받은 행 수로 판단한다.
 *   1 → 처음 보는 이벤트, 0 → 중복
 * INSERT IGNORE 는 중복 키 외의 일부 오류도 경고로 바꾸므로, 값 검증을 앱에서 먼저 하는 전제로 쓴다.
 */
@Repository
public class ProcessedEventRepository {

    private final JdbcTemplate jdbcTemplate;

    public ProcessedEventRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** @return 처음 처리하는 이벤트면 true */
    public boolean markProcessed(String eventId, String consumer, LocalDateTime now) {
        int rows = jdbcTemplate.update(
                "insert ignore into processed_event (event_id, consumer, processed_at) values (?, ?, ?)",
                eventId, consumer, now);
        return rows == 1;
    }
}
