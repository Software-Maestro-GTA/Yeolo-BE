package com.soma.yeolo.user.client;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.ProfileImage;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "profile-image.provider", havingValue = "r2")
public class R2ProfileImageStorage implements ProfileImageStorage {

    private final S3Client client;
    private final R2ProfileImageProperties properties;
    private final ProfileImageProperties limits;

    @PostConstruct
    public void verifyBucket() {
        properties.validate();
        client.headBucket(HeadBucketRequest.builder().bucket(properties.bucket()).build());
    }

    @Override
    public String store(UUID userId, ProfileImage image) {
        String fileName = UUID.randomUUID() + "." + image.format().getExtension();
        try {
            client.putObject(PutObjectRequest.builder()
                    .bucket(properties.bucket()).key(properties.userPrefix(userId) + fileName)
                    .ifNoneMatch("*")
                    .contentType(image.format().getContentType()).build(), RequestBody.fromBytes(image.content()));
            return properties.imageUrl(userId, fileName);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_UPLOAD_FAILED, e);
        }
    }

    public Optional<ProfileImage> read(UUID userId, String fileName) {
        var request = GetObjectRequest.builder()
                .bucket(properties.bucket()).key(properties.userPrefix(userId) + fileName).build();
        try (InputStream body = client.getObject(request)) {
            byte[] bytes = body.readNBytes(Math.toIntExact(limits.maxBytes() + 1));
            return Optional.of(ProfileImage.of(bytes, limits.maxBytes()));
        } catch (IOException | RuntimeException e) {
            if (e instanceof NoSuchKeyException missing && missing.statusCode() == 404) {
                return Optional.empty();
            }
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_READ_FAILED, e);
        }
    }

    /** 탈퇴 시 교체된 이전 사진도 모두 삭제한다. R2의 페이지 토큰은 객체 키와 다르다. */
    @Override
    public void deleteAll(UUID userId) {
        String prefix = properties.userPrefix(userId);
        var seen = new HashSet<String>();
        try {
            String token = null;
            while (true) {
                var page = client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(properties.bucket()).prefix(prefix).continuationToken(token).build());
                for (var object : page.contents()) {
                    Assert.state(object.key().startsWith(prefix), "Object outside user prefix");
                    deleteObject(object.key());
                }
                token = page.nextContinuationToken();
                if (Boolean.FALSE.equals(page.isTruncated())) {
                    Assert.state(token == null || token.isBlank(), "Unexpected R2 pagination cursor");
                    return;
                }
                Assert.state(Boolean.TRUE.equals(page.isTruncated()) && token != null
                        && !token.isBlank() && seen.add(token), "Invalid R2 pagination cursor");
            }
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_DELETE_FAILED, e);
        }
    }

    private void deleteObject(String key) {
        try {
            client.deleteObject(DeleteObjectRequest.builder().bucket(properties.bucket()).key(key).build());
        } catch (NoSuchKeyException e) {
            // 버킷 오류나 접근 실패는 전파하고, 이미 제거된 객체만 성공으로 간주한다.
            if (e.statusCode() != 404) {
                throw e;
            }
        }
    }
}
