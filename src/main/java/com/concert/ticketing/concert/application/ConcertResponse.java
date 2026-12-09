package com.concert.ticketing.concert.application;

import com.concert.ticketing.concert.domain.Concert;
import java.time.LocalDateTime;

/** 캐시에 저장되는 값. 엔티티 대신 불변 DTO 를 캐시해야 지연 로딩 프록시·변경 감지가 섞이지 않는다. */
public record ConcertResponse(Long id, String title, String venue, LocalDateTime startsAt, LocalDateTime openAt) {

    public static ConcertResponse from(Concert c) {
        return new ConcertResponse(c.getId(), c.getTitle(), c.getVenue(), c.getStartsAt(), c.getOpenAt());
    }
}
