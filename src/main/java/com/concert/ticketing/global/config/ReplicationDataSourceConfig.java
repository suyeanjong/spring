package com.concert.ticketing.global.config;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 읽기/쓰기 분리 (면접 문서 DB-016, DB-058, SD-074~SD-077).
 * ticketing.datasource.replica.url 이 설정된 경우에만 켜진다(docker compose --profile replica).
 * 설정이 없으면 스프링 부트 기본 DataSource 하나만 쓴다.
 *
 * 동작: @Transactional(readOnly = true) 인 메서드는 복제본(replica)으로, 나머지는 원본(primary)으로 보낸다.
 *
 * 왜 LazyConnectionDataSourceProxy 로 감싸나 — 스프링 트랜잭션 매니저는 트랜잭션을 시작할 때 커넥션부터 얻고,
 * 그다음에 readOnly 같은 속성을 동기화 매니저에 기록한다. 그대로 두면 라우팅 시점에는 readOnly 가 아직 false 라
 * 모든 요청이 원본으로 간다. 프록시는 실제 쿼리를 날리는 순간까지 커넥션 획득을 미뤄서, 그때는 readOnly 가 정해져 있다.
 *
 * 복제 지연(replication lag) 주의 — MySQL 복제는 기본 비동기라, 방금 원본에 쓴 데이터가 복제본에 아직 없을 수 있다.
 * "결제 직후 내 예약 조회" 처럼 자기가 쓴 것을 바로 읽어야 하는 곳(read-your-writes)은 readOnly 를 쓰지 않거나
 * 원본에서 읽어야 한다. 좌석 점유·결제 확정은 쓰기 트랜잭션이라 항상 원본을 본다.
 */
@Configuration
@ConditionalOnProperty(prefix = "ticketing.datasource.replica", name = "url")
public class ReplicationDataSourceConfig {

    enum Target { PRIMARY, REPLICA }

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource primaryDataSource(DataSourceProperties properties) {
        HikariDataSource ds = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        ds.setPoolName("primary-hikari");
        return ds;
    }

    @Bean
    public HikariDataSource replicaDataSource(DataSourceProperties properties,
                                              @Value("${ticketing.datasource.replica.url}") String replicaUrl) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(replicaUrl);
        ds.setUsername(properties.getUsername());
        ds.setPassword(properties.getPassword());
        ds.setPoolName("replica-hikari");
        ds.setMaximumPoolSize(20);
        ds.setReadOnly(true);
        return ds;
    }

    @Bean
    @Primary
    public DataSource dataSource(@Qualifier("primaryDataSource") DataSource primary,
                                 @Qualifier("replicaDataSource") DataSource replica) {
        AbstractRoutingDataSource routing = new AbstractRoutingDataSource() {
            @Override
            protected Object determineCurrentLookupKey() {
                return TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                        ? Target.REPLICA : Target.PRIMARY;
            }
        };
        routing.setTargetDataSources(Map.of(Target.PRIMARY, primary, Target.REPLICA, replica));
        routing.setDefaultTargetDataSource(primary);
        routing.afterPropertiesSet();
        return new LazyConnectionDataSourceProxy(routing);
    }
}
