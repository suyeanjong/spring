package com.concert.ticketing.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.Customizer;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtProvider jwtProvider, TokenStore tokenStore,
                                                   ObjectMapper objectMapper,
                                                   @Value("${ticketing.admin-emails:}") String adminEmails) throws Exception {
        Set<String> admins = Arrays.stream(adminEmails.split(","))
                .map(String::trim).filter(e -> !e.isEmpty()).collect(Collectors.toSet());
        http
                .cors(Customizer.withDefaults())   // 아래 corsConfigurationSource 빈을 사용
                // 세션·쿠키를 쓰지 않는 토큰 인증이므로 CSRF 토큰이 필요 없다 (브라우저가 자동으로 실어 보내는 자격 증명이 없음)
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()   // CORS preflight 는 인증 없이
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/concerts/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/concerts/*", "/api/concerts/*/seats").permitAll()
                        .requestMatchers("/actuator/**", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                writeProblem(res, objectMapper, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "인증이 필요합니다."))
                        .accessDeniedHandler((req, res, ex) ->
                                writeProblem(res, objectMapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "접근 권한이 없습니다.")))
                .addFilterBefore(new JwtAuthenticationFilter(jwtProvider, tokenStore, admins),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * CORS (면접 문서 NET-032~034, ETC-068).
     * 브라우저는 동일 출처 정책(SOP) 때문에 다른 출처(프론트 localhost:5173 → API localhost:8080)의 응답을 스크립트가 읽지 못하게 막는다.
     * 서버가 Access-Control-Allow-Origin 등으로 "이 출처는 허용" 이라고 답해야 브라우저가 풀어 준다.
     * Authorization 헤더나 JSON 본문을 쓰는 요청은 본 요청 전에 OPTIONS preflight 로 먼저 허락을 묻는다.
     * 허용 출처를 "*" 로 두면 자격 증명(쿠키)을 함께 쓸 수 없고 보안상도 위험하므로 명시 목록만 허용한다.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${ticketing.cors.allowed-origins:http://localhost:5173}") String origins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        config.setExposedHeaders(List.of("X-RateLimit-Remaining", "Retry-After"));
        config.setMaxAge(3600L);   // preflight 결과를 1시간 캐시 → OPTIONS 요청 횟수 감소
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        // BCrypt: 솔트 내장 + cost(2^10 라운드)로 일부러 느리게 → 유출 시 무차별 대입 비용을 키운다
        return new BCryptPasswordEncoder();
    }

    private static void writeProblem(jakarta.servlet.http.HttpServletResponse res, ObjectMapper om,
                                     HttpStatus status, String code, String detail) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        om.writeValue(res.getWriter(), Map.of(
                "title", code, "status", status.value(), "detail", detail, "code", code));
    }
}
