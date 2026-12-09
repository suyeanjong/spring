package com.concert.ticketing.concert.application;

/** 공연 정보가 바뀌었다는 애플리케이션 내부 이벤트. 커밋 후 캐시 무효화의 계기가 된다. */
public record ConcertChangedEvent(Long concertId) {
}
