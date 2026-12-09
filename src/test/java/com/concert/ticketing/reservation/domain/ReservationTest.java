package com.concert.ticketing.reservation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class ReservationTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 20, 0);

    private Reservation pending() {
        return new Reservation(10L, 1L, 132000, NOW, NOW.plusMinutes(5));
    }

    @Test
    void 만료_전_본인은_확정할_수_있다() {
        Reservation r = pending();
        r.confirm(10L, NOW.plusMinutes(1));
        assertThat(r.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void 만료_시각과_같거나_지나면_확정할_수_없다() {
        Reservation r = pending();
        assertThatThrownBy(() -> r.confirm(10L, NOW.plusMinutes(5)))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.RESERVATION_EXPIRED);
    }

    @Test
    void 남의_예약은_확정하거나_취소할_수_없다() {
        Reservation r = pending();
        assertThatThrownBy(() -> r.confirm(99L, NOW))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> r.cancel(99L, NOW))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void 확정된_예약은_취소할_수_없다() {
        Reservation r = pending();
        r.confirm(10L, NOW);
        assertThatThrownBy(() -> r.cancel(10L, NOW))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.RESERVATION_NOT_PENDING);
    }
}
