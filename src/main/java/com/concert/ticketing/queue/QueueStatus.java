package com.concert.ticketing.queue;

public record QueueStatus(State state, Long position, Long etaSeconds) {

    public enum State { WAITING, ACTIVE, NOT_IN_QUEUE }

    public static QueueStatus active() {
        return new QueueStatus(State.ACTIVE, 0L, 0L);
    }

    public static QueueStatus notInQueue() {
        return new QueueStatus(State.NOT_IN_QUEUE, null, null);
    }

    public static QueueStatus waiting(long position, long etaSeconds) {
        return new QueueStatus(State.WAITING, position, etaSeconds);
    }
}
