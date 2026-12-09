package com.concert.ticketing.reservation.api;

import com.concert.ticketing.auth.AuthMember;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;
import com.concert.ticketing.reservation.application.ReservationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /**
     * 좌석 임시 점유. ?strategy=PESSIMISTIC|OPTIMISTIC|REDIS_LOCK 으로 동시성 제어 방식을 골라 비교할 수 있다.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationResponse hold(@AuthenticationPrincipal AuthMember member,
                                    @Valid @RequestBody HoldRequest request,
                                    @RequestParam(required = false) LockStrategy strategy) {
        return reservationService.hold(member.id(), request.concertId(), request.seatId(), strategy);
    }

    @GetMapping("/me")
    public List<ReservationResponse> mine(@AuthenticationPrincipal AuthMember member) {
        return reservationService.myReservations(member.id());
    }

    @DeleteMapping("/{reservationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal AuthMember member, @PathVariable Long reservationId) {
        reservationService.cancel(member.id(), reservationId);
    }

    public record HoldRequest(@NotNull Long concertId, @NotNull Long seatId) {
    }
}
