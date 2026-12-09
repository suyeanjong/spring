package com.concert.ticketing.concert.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    /**
     * 비관적 락: SELECT ... FOR UPDATE.
     * InnoDB 는 이 행에 배타 락(X lock)을 걸고, 같은 행을 FOR UPDATE 로 읽으려는 다른 트랜잭션은
     * 커밋/롤백될 때까지 기다린다(innodb_lock_wait_timeout, 기본 50초).
     * PK 로 조회하므로 레코드 락만 걸린다 (범위 조건이면 갭 락까지 걸릴 수 있음).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Seat s where s.id = :id")
    Optional<Seat> findByIdForUpdate(@Param("id") Long id);

    /** idx_seat_concert_status (concert_id, status) 인덱스를 탄다. */
    List<Seat> findByConcertIdAndStatusOrderBySeatNo(Long concertId, SeatStatus status);

    List<Seat> findByConcertIdOrderBySeatNo(Long concertId);

    /**
     * 만료된 점유를 한 번에 해제하는 벌크 UPDATE.
     * 벌크 연산은 영속성 컨텍스트(1차 캐시)를 거치지 않으므로 clearAutomatically 로 캐시를 비운다.
     * version 도 올려서, 이 좌석을 들고 있던 낙관적 락 트랜잭션이 덮어쓰지 못하게 한다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
               set s.status = com.concert.ticketing.concert.domain.SeatStatus.AVAILABLE,
                   s.heldBy = null, s.heldUntil = null, s.version = s.version + 1
             where s.status = com.concert.ticketing.concert.domain.SeatStatus.HELD
               and s.heldUntil <= :now
            """)
    int releaseExpiredHolds(@Param("now") LocalDateTime now);
}
