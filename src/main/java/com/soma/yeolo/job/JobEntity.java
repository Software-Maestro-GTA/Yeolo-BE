package com.soma.yeolo.job;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.global.entity.BaseTimeEntity;
import com.soma.yeolo.job.JobSnapshot.Status;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "jobs", indexes = {
        @Index(name = "idx_jobs_status_created", columnList = "status, created_at"),
        @Index(name = "idx_jobs_status_updated", columnList = "status, updated_at")})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
class JobEntity extends BaseTimeEntity {
    private static final ObjectMapper JSON = new ObjectMapper();

    @EmbeddedId
    private JobKey id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private JobType jobType;

    @Column(nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> lastEvent;

    JobEntity(JobKey id, JobType type, String hash) {
        this.id = id;
        this.jobType = type;
        this.requestHash = hash;
        this.status = Status.RUNNING;
    }

    void record(Status next, Object payload) {
        if (status != Status.RUNNING) {
            throw new IllegalStateException("Job already finished");
        }
        status = next;
        lastEvent = JSON.convertValue(payload, new TypeReference<>() {});
    }

    JobSnapshot snapshot() {
        return new JobSnapshot(id, jobType, status, lastEvent, getCreatedAt(), getUpdatedAt());
    }
}
