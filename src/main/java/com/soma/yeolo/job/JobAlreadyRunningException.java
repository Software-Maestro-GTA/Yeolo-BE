package com.soma.yeolo.job;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;
import java.util.UUID;

public class JobAlreadyRunningException extends RuntimeException {
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Details(String code, UUID jobId, JobType jobType, String jobStatus,
                          String step, String message) {}

    private final Details details;

    JobAlreadyRunningException(JobSnapshot job) {
        super(job.type() == JobType.COURSE_GENERATION
                ? "이미 여행 코스를 생성하고 있습니다." : "이미 취향을 분석하고 있습니다.");
        Map<String, Object> progress = job.lastEvent() == null ? Map.of() : job.lastEvent();
        details = new Details("JOB_ALREADY_RUNNING", job.key().jobId(), job.type(), "RUNNING",
                (String) progress.get("step"), (String) progress.get("message"));
    }

    public Details details() {
        return details;
    }
}
