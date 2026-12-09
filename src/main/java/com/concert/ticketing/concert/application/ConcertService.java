package com.concert.ticketing.concert.application;

import com.concert.ticketing.concert.domain.ConcertRepository;
import com.concert.ticketing.concert.domain.SeatRepository;
import com.concert.ticketing.concert.domain.SeatStatus;
import com.concert.ticketing.global.cache.CacheNames;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConcertService {

    private final ConcertRepository concertRepository;
    private final SeatRepository seatRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ConcertService(ConcertRepository concertRepository, SeatRepository seatRepository,
                          ApplicationEventPublisher eventPublisher) {
        this.concertRepository = concertRepository;
        this.seatRepository = seatRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 공연 정보 수정. 캐시 무효화는 여기서 @CacheEvict 로 하지 않는다.
     * @CacheEvict 가 트랜잭션 커밋보다 먼저 실행되면, 그 틈에 들어온 조회가 "아직 커밋 전의 옛 값" 을 DB 에서 읽어
     * 다시 캐시에 넣어 버린다. 그래서 커밋이 끝난 뒤(AFTER_COMMIT) 무효화하도록 이벤트만 발행한다
     * (ConcertCacheFacade.onConcertChanged).
     */
    @Transactional
    public ConcertResponse changeTitle(Long concertId, String title) {
        var concert = concertRepository.findById(concertId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONCERT_NOT_FOUND));
        concert.changeTitle(title);
        eventPublisher.publishEvent(new ConcertChangedEvent(concertId));
        return ConcertResponse.from(concert);
    }

    /**
     * Cache-Aside(Look-Aside): 캐시에 있으면 반환, 없으면 DB 조회 후 캐시에 넣는다.
     * 공연 정보는 거의 바뀌지 않고 예매 오픈 순간 조회가 폭증하므로 캐시 효과가 가장 크다.
     *
     * sync = true: 캐시가 비어 있을 때 같은 키로 몰린 요청 중 한 스레드만 DB 를 조회하고
     * 나머지는 그 결과를 기다린다(인스턴스 내 Cache Stampede 완화).
     */
    @Cacheable(cacheNames = CacheNames.CONCERT, key = "#concertId", sync = true)
    @Transactional(readOnly = true)
    public ConcertResponse getConcert(Long concertId) {
        return concertRepository.findById(concertId)
                .map(ConcertResponse::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONCERT_NOT_FOUND));
    }

    /**
     * 좌석 상태는 초 단위로 바뀌므로 캐시하지 않는다. 캐시하면 "빈 좌석" 이라 보고 눌렀는데 이미 팔린
     * 경험이 늘어난다. 대신 (concert_id, status) 복합 인덱스로 DB 조회 자체를 싸게 만든다.
     */
    @Transactional(readOnly = true)
    public List<SeatResponse> getSeats(Long concertId, SeatStatus status) {
        var seats = status == null
                ? seatRepository.findByConcertIdOrderBySeatNo(concertId)
                : seatRepository.findByConcertIdAndStatusOrderBySeatNo(concertId, status);
        return seats.stream().map(SeatResponse::from).toList();
    }
}
