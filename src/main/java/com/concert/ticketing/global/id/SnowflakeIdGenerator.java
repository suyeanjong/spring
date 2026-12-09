package com.concert.ticketing.global.id;

import java.time.Clock;
import java.time.Instant;

/**
 * Snowflake 방식 64비트 ID (면접 문서 SD-100). 결제 주문번호에 쓴다.
 *
 *   0 | 41비트 타임스탬프(ms, 2026-01-01 기준) | 10비트 노드 ID | 12비트 순번
 *
 * 왜 AUTO_INCREMENT 를 안 쓰나 — 주문번호는 외부(PG, 고객센터, 영수증)에 노출된다.
 *   AUTO_INCREMENT 는 DB 에 INSERT 해야만 값이 생기고(PG 호출 전에 번호가 필요함),
 *   1, 2, 3 처럼 이어져 하루 주문량이 그대로 드러나며, DB 를 샤딩하면 겹친다.
 * 왜 UUID 를 안 쓰나 — 128비트라 크고, 무작위 UUID(v4)는 시간 순서가 없어 B+Tree 인덱스의 아무 곳에나
 *   끼어들어 페이지 분할이 잦다. Snowflake 는 시간순으로 증가해 인덱스 끝에 차곡차곡 붙는다.
 *
 * 한 노드에서 1ms 에 4,096개까지 만들 수 있고, 41비트 타임스탬프로 약 69년을 쓴다.
 * 노드 ID 가 겹치면 중복이 생기므로 인스턴스마다 다르게 준다 (SnowflakeConfig: 설정값 또는 Redis INCR 자동 할당).
 *
 * 주의: 64비트 정수는 JavaScript Number(안전 정수 2^53)로 정확히 표현되지 않는다.
 *   그래서 API 응답에서는 문자열로 내보낸다(PaymentResponse.orderNo).
 */
public class SnowflakeIdGenerator {

    static final long EPOCH = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    static final int NODE_BITS = 10;
    static final int SEQUENCE_BITS = 12;
    static final long MAX_NODE = (1L << NODE_BITS) - 1;
    static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;

    private final long nodeId;
    private final Clock clock;

    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(long nodeId, Clock clock) {
        if (nodeId < 0 || nodeId > MAX_NODE) {
            throw new IllegalArgumentException("node-id 는 0~" + MAX_NODE + " 이어야 합니다: " + nodeId);
        }
        this.nodeId = nodeId;
        this.clock = clock;
    }

    /**
     * synchronized: 같은 밀리초 안에서 순번을 하나씩 나눠 주려면 (lastTimestamp, sequence) 갱신이 원자적이어야 한다.
     * 임계 구역 안에 I/O 가 없어 매우 짧으므로 가상 스레드 피닝 문제도 사실상 없다.
     */
    public synchronized long nextId() {
        long now = clock.millis();
        if (now < lastTimestamp) {
            // 시계가 뒤로 감(NTP 보정 등). 그대로 진행하면 이미 쓴 ID 와 겹칠 수 있다.
            long drift = lastTimestamp - now;
            if (drift > 5) {
                throw new IllegalStateException("시계가 " + drift + "ms 뒤로 갔습니다. ID 생성을 거부합니다.");
            }
            now = waitUntil(lastTimestamp);
        }
        if (now == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {               // 이번 밀리초의 4,096개를 다 씀 → 다음 밀리초까지 대기
                now = waitUntil(lastTimestamp + 1);
            }
        } else {
            sequence = 0;
        }
        lastTimestamp = now;
        return ((now - EPOCH) << (NODE_BITS + SEQUENCE_BITS)) | (nodeId << SEQUENCE_BITS) | sequence;
    }

    private long waitUntil(long target) {
        long now = clock.millis();
        while (now < target) {
            Thread.onSpinWait();
            now = clock.millis();
        }
        return now;
    }

    /** ID 에서 생성 시각을 꺼낸다(디버깅·정렬 확인용). */
    public static Instant timestampOf(long id) {
        return Instant.ofEpochMilli((id >>> (NODE_BITS + SEQUENCE_BITS)) + EPOCH);
    }

    public static long nodeOf(long id) {
        return (id >>> SEQUENCE_BITS) & MAX_NODE;
    }
}
