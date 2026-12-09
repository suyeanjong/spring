package com.concert.ticketing.auth;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.member.Member;
import com.concert.ticketing.member.MemberRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final TokenStore tokenStore;
    private final Clock clock;

    public AuthService(MemberRepository memberRepository, PasswordEncoder passwordEncoder, JwtProvider jwtProvider,
                       TokenStore tokenStore, Clock clock) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.tokenStore = tokenStore;
        this.clock = clock;
    }

    @Transactional
    public Long signup(String email, String rawPassword, String name) {
        // existsByEmail 은 빠른 실패용일 뿐이다. 두 요청이 동시에 통과할 수 있으므로
        // 최종 중복 방지는 DB 의 UNIQUE 제약(uk_member_email)이 맡는다.
        if (memberRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.EMAIL_DUPLICATED);
        }
        try {
            Member member = memberRepository.saveAndFlush(
                    new Member(email, passwordEncoder.encode(rawPassword), name, LocalDateTime.now(clock)));
            return member.getId();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.EMAIL_DUPLICATED, e);
        }
    }

    @Transactional(readOnly = true)
    public Tokens login(String email, String rawPassword) {
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
        // "이메일이 없음" 과 "비밀번호 틀림" 을 같은 에러로 응답 → 가입 여부를 알아내는 계정 열거 공격 방지
        if (!passwordEncoder.matches(rawPassword, member.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        return new Tokens(jwtProvider.createAccessToken(member.getId(), member.getEmail()),
                tokenStore.issue(member.getId()));
    }

    @Transactional(readOnly = true)
    public Tokens refresh(String refreshToken) {
        TokenStore.Rotated rotated = tokenStore.rotate(refreshToken);
        Member member = memberRepository.findById(rotated.memberId())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        return new Tokens(jwtProvider.createAccessToken(member.getId(), member.getEmail()), rotated.refreshToken());
    }

    public void logout(AuthMember member, String refreshToken) {
        if (member != null) {
            tokenStore.blacklistAccessToken(member.tokenId(), member.expiresAtEpochSecond());
        }
        if (refreshToken != null) {
            tokenStore.revoke(refreshToken);
        }
    }

    public record Tokens(String accessToken, String refreshToken) {
    }
}
