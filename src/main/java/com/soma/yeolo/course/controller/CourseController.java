package com.soma.yeolo.course.controller;

import com.soma.yeolo.course.dto.CourseCreationRequest;
import com.soma.yeolo.course.service.CourseCreationService;
import com.soma.yeolo.job.JobStreams;
import com.soma.yeolo.job.JobType;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/courses")
@RequiredArgsConstructor
public class CourseController {

    private final CourseCreationService service;
    private final JobStreams jobs;

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter start(@AuthenticationPrincipal UUID userId,
                            @RequestHeader(value = "Idempotency-Key", required = false) String key,
                            @Valid @RequestBody CourseCreationRequest request,
                            HttpServletResponse response) {
        return jobs.start(userId, JobType.COURSE_GENERATION, key, request,
                () -> service.create(userId, request), response);
    }

    @GetMapping(value = "/generation/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter reconnect(@AuthenticationPrincipal UUID userId, @PathVariable String jobId,
                                HttpServletResponse response) {
        return jobs.reconnect(userId, jobId, JobType.COURSE_GENERATION, () -> {}, response);
    }
}
