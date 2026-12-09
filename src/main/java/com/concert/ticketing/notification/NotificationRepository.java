package com.concert.ticketing.notification;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findTop50ByMemberIdOrderByIdDesc(Long memberId);

    long countByMemberId(Long memberId);
}
