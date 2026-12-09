package com.concert.ticketing.auth;

/** 인증된 요청의 주체. 컨트롤러에서 @AuthenticationPrincipal AuthMember 로 받는다. */
public record AuthMember(Long id, String email, String tokenId, long expiresAtEpochSecond) {
}
