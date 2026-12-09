package com.concert.ticketing.global.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * LocalDateTime.now() 를 코드 곳곳에서 직접 부르면 "시간이 흐른 뒤" 를 테스트할 수 없다.
 * Clock 을 주입받으면 테스트에서 고정·이동된 시계로 바꿔 끼울 수 있다.
 * DB 컬럼은 UTC 로 저장한다 (hibernate.jdbc.time_zone=UTC).
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
