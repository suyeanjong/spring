package com.concert.ticketing.queue;

import com.concert.ticketing.auth.AuthMember;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 클라이언트는 POST 로 줄을 서고, GET 으로 몇 초마다 순번을 확인(폴링)한다.
 * 대안: SSE/WebSocket 푸시. 폴링은 단순하고 서버에 연결 상태를 남기지 않는 대신 요청 수가 많다
 * → 상태 조회는 Redis 만 보고 DB 를 건드리지 않도록 설계했다.
 */
@RestController
@RequestMapping("/api/concerts/{concertId}/queue")
public class QueueController {

    private final WaitingQueueService queueService;

    public QueueController(WaitingQueueService queueService) {
        this.queueService = queueService;
    }

    @PostMapping
    public QueueStatus enter(@PathVariable Long concertId, @AuthenticationPrincipal AuthMember member) {
        return queueService.enter(concertId, member.id());
    }

    @GetMapping("/me")
    public QueueStatus status(@PathVariable Long concertId, @AuthenticationPrincipal AuthMember member) {
        return queueService.status(concertId, member.id());
    }
}
