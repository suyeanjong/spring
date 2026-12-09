package com.concert.ticketing.coupon;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * 선착순 쿠폰 발급.
 *
 * 나쁜 방법: SELECT count(*) → 100 미만이면 INSERT.
 *   두 요청이 동시에 count=99 를 읽으면 둘 다 INSERT → 101장 발급 (Check-Then-Act 경쟁 조건).
 *
 * 이 프로젝트의 방법: Redis Lua 로 "중복 확인 + 수량 확인 + 발급 기록" 을 원자적으로 처리.
 *   Redis 는 명령을 싱글 스레드로 하나씩 실행하므로 스크립트 실행 중에 끼어드는 요청이 없다.
 *   DB 행 락 없이 수천 TPS 를 처리하고, DB 에는 이미 당첨이 확정된 사람만 INSERT 한다.
 *
 * Redis 와 DB 사이의 불일치: Redis 에 기록됐는데 DB INSERT 가 실패하면 SREM 으로 되돌린다(보상).
 * 그래도 서버가 그 사이에 죽으면 Redis 에만 남는 경우가 생긴다 → 대량 트래픽 환경에선
 * 발급 이벤트를 Kafka 로 보내 컨슈머가 DB 에 쓰는 방식(비동기 + 재시도)으로 확장한다.
 */
@Service
public class CouponService {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> couponIssueScript;
    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;
    private final TicketingMetrics metrics;
    private final Clock clock;
    /** 쿠폰 총수량은 바뀌지 않으므로 로컬 메모리에 캐시해 요청마다 DB 를 조회하지 않는다. */
    private final Map<Long, Integer> quantityCache = new ConcurrentHashMap<>();

    public CouponService(StringRedisTemplate redis, RedisScript<Long> couponIssueScript,
                         CouponRepository couponRepository, CouponIssueRepository couponIssueRepository,
                         TicketingMetrics metrics, Clock clock) {
        this.redis = redis;
        this.couponIssueScript = couponIssueScript;
        this.couponRepository = couponRepository;
        this.couponIssueRepository = couponIssueRepository;
        this.metrics = metrics;
        this.clock = clock;
    }

    public Long issue(Long couponId, Long memberId) {
        int quantity = quantityCache.computeIfAbsent(couponId, id -> couponRepository.findById(id)
                .map(Coupon::getTotalQuantity)
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND)));

        String issuedKey = issuedKey(couponId);
        Long result = redis.execute(couponIssueScript, List.of(issuedKey),
                String.valueOf(memberId), String.valueOf(quantity));

        if (result == null || result == 0L) {
            metrics.couponIssue("sold_out");
            throw new BusinessException(ErrorCode.COUPON_SOLD_OUT);
        }
        if (result == -1L) {
            metrics.couponIssue("duplicated");
            throw new BusinessException(ErrorCode.COUPON_ALREADY_ISSUED);
        }

        try {
            CouponIssue issue = couponIssueRepository.save(
                    new CouponIssue(couponId, memberId, LocalDateTime.now(clock)));
            metrics.couponIssue("issued");
            return issue.getId();
        } catch (DataIntegrityViolationException e) {
            // DB 에 이미 있음 (Redis 데이터가 유실되었다가 재기동된 경우 등) → Redis 는 그대로 두는 게 맞다
            metrics.couponIssue("duplicated");
            throw new BusinessException(ErrorCode.COUPON_ALREADY_ISSUED, e);
        } catch (RuntimeException e) {
            redis.opsForSet().remove(issuedKey, String.valueOf(memberId));   // 보상: 자리를 돌려준다
            throw e;
        }
    }

    static String issuedKey(Long couponId) {
        return "coupon:" + couponId + ":issued";
    }
}
