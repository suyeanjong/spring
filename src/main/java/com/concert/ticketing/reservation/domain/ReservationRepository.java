package com.concert.ticketing.reservation.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /**
     * 잠금 읽기(locking read)는 MVCC 스냅샷이 아니라 "가장 최근에 커밋된 값" 을 읽는다.
     * 그래서 다른 트랜잭션(만료 배치)이 방금 EXPIRED 로 바꾼 것을 놓치지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    @Query("select r.seatId from Reservation r where r.id = :id")
    Optional<Long> findSeatIdById(@Param("id") Long id);

    /** idx_reservation_member_created (member_id, created_at) 로 정렬까지 인덱스에서 해결 */
    List<Reservation> findTop20ByMemberIdOrderByCreatedAtDesc(Long memberId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Reservation r
               set r.status = com.concert.ticketing.reservation.domain.ReservationStatus.EXPIRED,
                   r.updatedAt = :now
             where r.status = com.concert.ticketing.reservation.domain.ReservationStatus.PENDING
               and r.expiresAt <= :now
            """)
    int expirePending(@Param("now") LocalDateTime now);
}
