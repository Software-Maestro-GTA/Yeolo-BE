package com.soma.yeolo.job;

import java.time.Instant;
import java.util.Map;

public record JobSnapshot(JobKey key, JobType type, Status status, Map<String, Object> lastEvent,
                          Instant createdAt, Instant updatedAt) {
    public enum Status {
        RUNNING("progress"), COMPLETED("complete"), FAILED("error");

        final String event;

        Status(String event) {
            this.event = event;
        }
    }

    boolean terminal() {
        return status != Status.RUNNING;
    }
}
