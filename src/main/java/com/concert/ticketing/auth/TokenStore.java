package com.concert.ticketing.auth;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 리프레시 토큰 저장소 (Redis) — Refresh Token Rotation + 재사용 탐지.
 *
 * 키 구조
 *   refresh:{token}          → "{memberId}:{familyId}"   현재 유효한 토큰
 *   refresh:used:{token}     → "{familyId}"              이미 한 번 쓰고 교체된 토큰
 *   refresh:family:{family}  → "{token}"                 이 계열(로그인 1회)의 현재 토큰
 *   blacklist:{jti}          → "1"                       로그아웃된 액세스 토큰 (남은 만료시간만큼 TTL)
 *
 * 리프레시할 때마다 새 토큰을 주고 옛 토큰을 used 로 옮긴다. 누군가 used 토큰을 다시 내밀면
 * 토큰이 탈취되어 공격자와 사용자 중 한쪽이 옛 토큰을 쓰고 있다는 뜻이므로 계열 전체를 폐기한다.
 */
@Component
public class TokenStore {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final Duration refreshTtl;
    private final Clock clock;

    public TokenStore(StringRedisTemplate redis, TicketingProperties properties, Clock clock) {
        this.redis = redis;
        this.refreshTtl = properties.jwt().refreshTokenTtl();
        this.clock = clock;
    }

    public String issue(Long memberId) {
        return issueInFamily(memberId, UUID.randomUUID().toString());
    }

    /** @return 회전된 새 토큰과 회원 ID */
    public Rotated rotate(String refreshToken) {
        // GETDEL: 읽기와 삭제를 한 명령으로 → 같은 토큰으로 동시에 두 번 리프레시해도 한 쪽만 성공
        String value = redis.opsForValue().getAndDelete(key(refreshToken));
        if (value == null) {
            String reusedFamily = redis.opsForValue().get(usedKey(refreshToken));
            if (reusedFamily != null) {
                revokeFamily(reusedFamily);
                throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
            }
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }
        String[] parts = value.split(":", 2);
        Long memberId = Long.valueOf(parts[0]);
        String familyId = parts[1];
        redis.opsForValue().set(usedKey(refreshToken), familyId, refreshTtl);
        return new Rotated(memberId, issueInFamily(memberId, familyId));
    }

    public void revoke(String refreshToken) {
        String value = redis.opsForValue().getAndDelete(key(refreshToken));
        if (value != null) {
            redis.delete(familyKey(value.split(":", 2)[1]));
        }
    }

    public void blacklistAccessToken(String jti, long expiresAtEpochSecond) {
        long remaining = expiresAtEpochSecond - clock.instant().getEpochSecond();
        if (remaining > 0) {
            redis.opsForValue().set("blacklist:" + jti, "1", Duration.ofSeconds(remaining));
        }
    }

    public boolean isBlacklisted(String jti) {
        return Boolean.TRUE.equals(redis.hasKey("blacklist:" + jti));
    }

    private String issueInFamily(Long memberId, String familyId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(key(token), memberId + ":" + familyId, refreshTtl);
        redis.opsForValue().set(familyKey(familyId), token, refreshTtl);
        return token;
    }

    private void revokeFamily(String familyId) {
        String current = redis.opsForValue().getAndDelete(familyKey(familyId));
        if (current != null) {
            redis.delete(key(current));
        }
    }

    private static String key(String token) {
        return "refresh:" + token;
    }

    private static String usedKey(String token) {
        return "refresh:used:" + token;
    }

    private static String familyKey(String familyId) {
        return "refresh:family:" + familyId;
    }

    public record Rotated(Long memberId, String refreshToken) {
    }
}
