package com.concert.ticketing.concert.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class SeatTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 20, 0);

    @Test
    void 빈_좌석은_점유할_수_있다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);

        seat.hold(10L, NOW, NOW.plusMinutes(5));

        assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD);
        assertThat(seat.isHeldBy(10L, NOW)).isTrue();
    }

    @Test
    void 점유_중인_좌석은_다른_사람이_점유할_수_없다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);
        seat.hold(10L, NOW, NOW.plusMinutes(5));

        assertThatThrownBy(() -> seat.hold(20L, NOW.plusMinutes(1), NOW.plusMinutes(6)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.SEAT_NOT_AVAILABLE);
    }

    @Test
    void 점유_시간이_지난_좌석은_배치가_돌기_전이라도_다시_점유할_수_있다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);
        seat.hold(10L, NOW, NOW.plusMinutes(5));

        LocalDateTime later = NOW.plusMinutes(6);
        seat.hold(20L, later, later.plusMinutes(5));

        assertThat(seat.isHeldBy(20L, later)).isTrue();
        assertThat(seat.isHeldBy(10L, later)).isFalse();
    }

    @Test
    void 점유자_본인이_만료_전에만_구매를_확정할_수_있다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);
        seat.hold(10L, NOW, NOW.plusMinutes(5));

        assertThatThrownBy(() -> seat.sell(20L, NOW.plusMinutes(1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> seat.sell(10L, NOW.plusMinutes(5))).isInstanceOf(BusinessException.class);

        seat.sell(10L, NOW.plusMinutes(4));
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.SOLD);
    }

    @Test
    void 팔린_좌석은_다시_점유할_수_없다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);
        seat.hold(10L, NOW, NOW.plusMinutes(5));
        seat.sell(10L, NOW.plusMinutes(1));

        assertThatThrownBy(() -> seat.hold(20L, NOW.plusHours(1), NOW.plusHours(2)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 다른_사람의_점유는_해제되지_않는다() {
        Seat seat = new Seat(1L, "R001", "R", 132000);
        seat.hold(10L, NOW, NOW.plusMinutes(5));

        seat.release(20L);
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD);

        seat.release(10L);
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
    }
}
