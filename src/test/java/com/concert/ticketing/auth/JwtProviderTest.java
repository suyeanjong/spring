package com.concert.ticketing.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JwtProviderTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-0123456789";
    private static final Instant T0 = Instant.parse("2027-01-01T00:00:00Z");

    private static TicketingProperties props(String secret) {
        return new TicketingProperties(
                new TicketingProperties.Jwt(secret, Duration.ofMinutes(15), Duration.ofDays(14)),
                null, null, null, null, null);
    }

    @Test
    void 발급한_토큰을_검증하면_회원_정보가_복원된다() {
        JwtProvider provider = new JwtProvider(props(SECRET), Clock.fixed(T0, ZoneOffset.UTC));

        AuthMember member = provider.parse(provider.createAccessToken(7L, "a@b.com"));

        assertThat(member.id()).isEqualTo(7L);
        assertThat(member.email()).isEqualTo("a@b.com");
        assertThat(member.tokenId()).isNotBlank();
        assertThat(member.expiresAtEpochSecond()).isEqualTo(T0.plus(Duration.ofMinutes(15)).getEpochSecond());
    }

    @Test
    void 만료된_토큰은_거부된다() {
        String token = new JwtProvider(props(SECRET), Clock.fixed(T0, ZoneOffset.UTC))
                .createAccessToken(7L, "a@b.com");
        JwtProvider later = new JwtProvider(props(SECRET), Clock.fixed(T0.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));

        assertThatThrownBy(() -> later.parse(token)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 다른_키로_서명된_토큰은_거부된다() {
        String token = new JwtProvider(props(SECRET), Clock.fixed(T0, ZoneOffset.UTC))
                .createAccessToken(7L, "a@b.com");
        JwtProvider other = new JwtProvider(props("another-secret-another-secret-another-0123"),
                Clock.fixed(T0, ZoneOffset.UTC));

        assertThatThrownBy(() -> other.parse(token)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 변조된_토큰은_거부된다() {
        JwtProvider provider = new JwtProvider(props(SECRET), Clock.fixed(T0, ZoneOffset.UTC));
        String token = provider.createAccessToken(7L, "a@b.com");
        // 서명 부분의 첫 글자(6비트 모두 유효)를 바꾼다
        int sigStart = token.lastIndexOf('.') + 1;
        char first = token.charAt(sigStart);
        String tampered = token.substring(0, sigStart) + (first == 'A' ? 'B' : 'A') + token.substring(sigStart + 1);

        assertThatThrownBy(() -> provider.parse(tampered)).isInstanceOf(BusinessException.class);
    }
}
