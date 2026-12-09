package com.concert.ticketing.payment;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.time.Duration;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 멱등성(Idempotency): 같은 요청을 여러 번 보내도 결과가 한 번 보낸 것과 같아야 한다.
 * 결제 버튼 연타, 모바일 네트워크 타임아웃 후 자동 재시도 때문에 같은 결제 요청이 여러 번 올 수 있다.
 *
 * 클라이언트가 요청마다 고유한 Idempotency-Key(UUID) 를 헤더에 담아 보내고, 서버는 키별 상태를 기록한다.
 *   idem:{memberId}:{key} = "P|{fingerprint}"            처리 중
 *                        = "D|{fingerprint}|{응답 JSON}"  완료 → 재요청엔 저장된 응답을 그대로 반환
 * fingerprint 는 요청 본문 요약. 같은 키로 다른 내용을 보내면 거절한다(클라이언트 버그 방지).
 */
@Component
public class IdempotencyStore {

    private static final Duration PROCESSING_TTL = Duration.ofSeconds(60);
    private static final Duration DONE_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;

    public IdempotencyStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * @return 이미 완료된 요청이면 저장된 응답 JSON, 새 요청이면 empty (이때 호출자가 처리를 진행)
     */
    public Optional<String> begin(Long memberId, String key, String fingerprint) {
        String redisKey = redisKey(memberId, key);
        for (int attempt = 0; attempt < 2; attempt++) {
            Boolean acquired = redis.opsForValue().setIfAbsent(redisKey, "P|" + fingerprint, PROCESSING_TTL);
            if (Boolean.TRUE.equals(acquired)) {
                return Optional.empty();
            }
            String value = redis.opsForValue().get(redisKey);
            if (value == null) {
                continue;   // SET NX 실패와 GET 사이에 만료됨 → 한 번 더 시도
            }
            String[] parts = value.split("\\|", 3);
            if (!parts[1].equals(fingerprint)) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            if ("P".equals(parts[0])) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_IN_PROGRESS);
            }
            return Optional.of(parts[2]);
        }
        throw new BusinessException(ErrorCode.IDEMPOTENCY_IN_PROGRESS);
    }

    public void complete(Long memberId, String key, String fingerprint, String responseJson) {
        redis.opsForValue().set(redisKey(memberId, key), "D|" + fingerprint + "|" + responseJson, DONE_TTL);
    }

    /** 실패한 요청은 키를 지워 클라이언트가 같은 키로 재시도할 수 있게 한다. */
    public void abort(Long memberId, String key) {
        redis.delete(redisKey(memberId, key));
    }

    private static String redisKey(Long memberId, String key) {
        return "idem:" + memberId + ":" + key;
    }
}
