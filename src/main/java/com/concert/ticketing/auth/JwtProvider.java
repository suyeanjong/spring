package com.concert.ticketing.auth;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Access Token = 서명된 JWT (HS256).
 * 서버는 토큰을 저장하지 않고 서명만 검증한다(무상태) → 수평 확장에 유리.
 * 대가: 발급한 토큰을 중간에 무효화할 수 없다 → 짧은 만료(15분) + 로그아웃 시 jti 블랙리스트로 보완.
 */
@Component
public class JwtProvider {

    private final SecretKey key;
    private final TicketingProperties.Jwt props;
    private final Clock clock;

    public JwtProvider(TicketingProperties properties, Clock clock) {
        this.props = properties.jwt();
        // HS256 은 256비트(32바이트) 이상의 키가 필요하다. 짧으면 Keys.hmacShaKeyFor 가 예외를 던진다.
        this.key = Keys.hmacShaKeyFor(props.secret().getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String createAccessToken(Long memberId, String email) {
        Instant now = clock.instant();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(memberId))
                .claim("email", email)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(props.accessTokenTtl())))
                .signWith(key)
                .compact();
    }

    public AuthMember parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return new AuthMember(
                    Long.valueOf(claims.getSubject()),
                    claims.get("email", String.class),
                    claims.getId(),
                    claims.getExpiration().toInstant().getEpochSecond());
        } catch (JwtException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN, e);
        }
    }
}
