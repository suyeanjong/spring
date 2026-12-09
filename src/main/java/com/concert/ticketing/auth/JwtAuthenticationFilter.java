package com.concert.ticketing.auth;

import com.concert.ticketing.global.error.BusinessException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authorization: Bearer {jwt} 를 검증해 SecurityContext 에 인증 정보를 넣는다.
 * 토큰이 없거나 잘못되면 아무것도 넣지 않고 다음 필터로 넘긴다 →
 * 보호된 URL 이면 Spring Security 가 AuthenticationEntryPoint(401) 로 응답한다.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtProvider jwtProvider;
    private final TokenStore tokenStore;
    private final Set<String> adminEmails;

    public JwtAuthenticationFilter(JwtProvider jwtProvider, TokenStore tokenStore, Set<String> adminEmails) {
        this.jwtProvider = jwtProvider;
        this.tokenStore = tokenStore;
        this.adminEmails = adminEmails;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER)) {
            try {
                AuthMember member = jwtProvider.parse(header.substring(BEARER.length()));
                if (!tokenStore.isBlacklisted(member.tokenId())) {
                    // 학습용 단순화: 설정의 관리자 이메일이면 ROLE_ADMIN. 실서비스는 회원 테이블의 역할 컬럼을 쓴다.
                    var authorities = adminEmails.contains(member.email())
                            ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
                            : List.of(new SimpleGrantedAuthority("ROLE_USER"));
                    var auth = new UsernamePasswordAuthenticationToken(member, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } catch (BusinessException ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
