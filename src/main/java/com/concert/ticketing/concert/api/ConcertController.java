package com.concert.ticketing.concert.api;

import com.concert.ticketing.concert.application.ConcertCacheFacade;
import com.concert.ticketing.concert.application.ConcertResponse;
import com.concert.ticketing.concert.application.ConcertService;
import com.concert.ticketing.concert.application.SeatResponse;
import com.concert.ticketing.concert.domain.SeatStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/concerts")
public class ConcertController {

    private final ConcertService concertService;
    private final ConcertCacheFacade concertCache;

    public ConcertController(ConcertService concertService, ConcertCacheFacade concertCache) {
        this.concertService = concertService;
        this.concertCache = concertCache;
    }

    @GetMapping("/{concertId}")
    public ConcertResponse getConcert(@PathVariable Long concertId) {
        return concertCache.getConcert(concertId);   // L1(Caffeine) → L2(Redis) → DB
    }

    /** 관리자 전용 (SecurityConfig 에서 ROLE_ADMIN). 수정 후 모든 서버의 캐시가 무효화되는 흐름을 보여 준다. */
    @PatchMapping("/{concertId}")
    public ConcertResponse changeTitle(@PathVariable Long concertId, @Valid @RequestBody ChangeTitleRequest request) {
        return concertCache.changeTitle(concertId, request.title());
    }

    public record ChangeTitleRequest(@NotBlank @Size(max = 200) String title) {
    }

    @GetMapping("/{concertId}/seats")
    public List<SeatResponse> getSeats(@PathVariable Long concertId,
                                       @RequestParam(required = false) SeatStatus status) {
        return concertService.getSeats(concertId, status);
    }
}
