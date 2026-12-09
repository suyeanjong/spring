package com.concert.ticketing.payment;

import com.concert.ticketing.auth.AuthMember;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public PaymentResponse pay(@AuthenticationPrincipal AuthMember member,
                               @RequestHeader("Idempotency-Key")
                               @Pattern(regexp = "^[A-Za-z0-9-]{8,64}$") String idempotencyKey,
                               @Valid @RequestBody PayRequest request) {
        return paymentService.pay(member.id(), idempotencyKey, request.reservationId(), request.couponId());
    }

    public record PayRequest(@NotNull Long reservationId, Long couponId) {
    }
}
