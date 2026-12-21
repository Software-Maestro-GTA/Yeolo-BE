package com.soma.yeolo.tasteprofile.controller;

import com.soma.yeolo.consent.service.PhotoAnalysisConsentChecker;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.service.BehaviorTasteProfileService;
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
@RequestMapping("/api/users/me/taste-profile")
@RequiredArgsConstructor
public class TasteProfileController {

    private final BehaviorTasteProfileService service;
    private final JobStreams jobs;
    private final PhotoAnalysisConsentChecker consent;

    @PostMapping(value = "/analysis", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter start(@AuthenticationPrincipal UUID userId,
                            @RequestHeader(value = "Idempotency-Key", required = false) String key,
                            @Valid @RequestBody BehaviorAnalysisRequest request,
                            HttpServletResponse response) {
        consent.requireAgreed(userId);
        return jobs.start(userId, JobType.TASTE_ANALYSIS, key, request,
                service.analyze(userId, request), response);
    }

    @GetMapping(value = "/analysis/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter reconnect(@AuthenticationPrincipal UUID userId, @PathVariable String jobId,
                                HttpServletResponse response) {
        return jobs.reconnect(userId, jobId, JobType.TASTE_ANALYSIS, () -> consent.requireAgreed(userId), response);
    }
}
