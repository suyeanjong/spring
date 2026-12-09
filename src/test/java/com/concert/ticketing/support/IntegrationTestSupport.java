package com.concert.ticketing.support;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

/**
 * 진짜 MySQL·Redis·Kafka 를 Docker 로 띄워 통합 테스트한다 (Testcontainers).
 * H2 같은 인메모리 DB 로는 FOR UPDATE SKIP LOCKED, InnoDB 락 동작, MySQL 방언을 그대로 검증할 수 없다.
 *
 * 컨테이너는 static 으로 한 번만 띄워 모든 테스트 클래스가 공유한다(싱글턴 컨테이너 패턴) → 테스트 시간 단축.
 * 테스트 간 데이터 간섭을 피하려고 각 테스트는 서로 다른 좌석·회원 ID 대역을 쓴다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Tag("integration")
public abstract class IntegrationTestSupport {

    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("ticketing")
            .withUsername("ticketing")
            .withPassword("ticketing");

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine")
            .withExposedPorts(6379);

    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    static {
        Startables.deepStart(MYSQL, REDIS, KAFKA).join();
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl() + "?serverTimezone=UTC");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
