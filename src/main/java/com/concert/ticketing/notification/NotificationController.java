package com.concert.ticketing.notification;

import com.concert.ticketing.auth.AuthMember;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationRepository notificationRepository;

    public NotificationController(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @GetMapping("/me")
    @Transactional(readOnly = true)
    public List<NotificationResponse> mine(@AuthenticationPrincipal AuthMember member) {
        return notificationRepository.findTop50ByMemberIdOrderByIdDesc(member.id()).stream()
                .map(n -> new NotificationResponse(n.getId(), n.getMessage(), n.getCreatedAt()))
                .toList();
    }

    public record NotificationResponse(Long id, String message, LocalDateTime createdAt) {
    }
}
