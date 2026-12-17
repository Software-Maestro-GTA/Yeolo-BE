package com.soma.yeolo.user.controller;

import com.soma.yeolo.user.client.OciProfileImageProperties;
import com.soma.yeolo.user.client.OciProfileImageStorage;
import com.soma.yeolo.user.repository.UserRepository;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 계정의 현재 사진만 제공한다. 임의의 버킷 키나 교체 전 URL은 허용하지 않는다. */
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "profile-image.provider", havingValue = "oci")
public class ProfileImageController {

    private static final Pattern FILE_NAME = Pattern.compile(
            "[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}[.](jpg|png|webp)");

    private final UserRepository users;
    private final OciProfileImageProperties properties;
    private final OciProfileImageStorage storage;

    @GetMapping("/api/profile-images/{userId}/{fileName}")
    public ResponseEntity<byte[]> get(@PathVariable UUID userId, @PathVariable String fileName) {
        if (!FILE_NAME.matcher(fileName).matches()
                || !users.existsByIdAndDeletedAtIsNullAndProfileImageCustomizedTrueAndProfileImageUrl(
                        userId, properties.imageUrl(userId, fileName))) {
            return ResponseEntity.notFound().build();
        }
        return storage.read(userId, fileName)
                .map(image -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .contentType(MediaType.parseMediaType(image.format().getContentType()))
                        .body(image.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
