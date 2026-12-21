package com.soma.yeolo.user.client;

import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.objectstorage.ObjectStorage;
import com.oracle.bmc.objectstorage.model.Bucket;
import com.oracle.bmc.objectstorage.model.ListObjects;
import com.oracle.bmc.objectstorage.requests.DeleteObjectRequest;
import com.oracle.bmc.objectstorage.requests.GetBucketRequest;
import com.oracle.bmc.objectstorage.requests.GetObjectRequest;
import com.oracle.bmc.objectstorage.requests.ListObjectsRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.ProfileImage;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "profile-image.provider", havingValue = "oci")
public class OciProfileImageStorage implements ProfileImageStorage {

    private final ObjectStorage client;
    private final OciProfileImageProperties properties;
    private final ProfileImageProperties limits;

    /** 공개 버킷은 이전 사진도 노출하며, 버전 관리 버킷은 일반 삭제 후에도 원본이 남는다. */
    @PostConstruct
    void verifyBucket() {
        Bucket bucket = client.getBucket(GetBucketRequest.builder()
                .namespaceName(properties.namespace()).bucketName(properties.bucket()).build()).getBucket();
        Assert.state(bucket.getPublicAccessType() == Bucket.PublicAccessType.NoPublicAccess
                        && bucket.getVersioning() == Bucket.Versioning.Disabled,
                "Profile images require a private OCI bucket with versioning disabled");
    }

    @Override
    public String store(UUID userId, ProfileImage image) {
        String fileName = UUID.randomUUID() + "." + image.format().getExtension();
        try {
            client.putObject(PutObjectRequest.builder()
                    .namespaceName(properties.namespace()).bucketName(properties.bucket())
                    .objectName(properties.userPrefix(userId) + fileName)
                    .ifNoneMatch("*")
                    .contentType(image.format().getContentType())
                    .contentLength((long) image.content().length)
                    .putObjectBody(new ByteArrayInputStream(image.content()))
                    .build());
            return properties.imageUrl(userId, fileName);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_UPLOAD_FAILED, e);
        }
    }

    public Optional<ProfileImage> read(UUID userId, String fileName) {
        var request = GetObjectRequest.builder()
                .namespaceName(properties.namespace()).bucketName(properties.bucket())
                .objectName(properties.userPrefix(userId) + fileName).build();
        try (InputStream body = client.getObject(request).getInputStream()) {
            byte[] bytes = body.readNBytes(Math.toIntExact(limits.maxBytes() + 1));
            return Optional.of(ProfileImage.of(bytes, limits.maxBytes()));
        } catch (BmcException e) {
            if (isMissingObject(e)) {
                return Optional.empty();
            }
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_READ_FAILED, e);
        } catch (IOException | RuntimeException e) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_READ_FAILED, e);
        }
    }

    /** 탈퇴 시 교체된 이전 사진도 모두 삭제한다. OCI의 nextStartWith는 다음 페이지의 첫 키다. */
    @Override
    public void deleteAll(UUID userId) {
        String prefix = properties.userPrefix(userId);
        try {
            verifyBucket();
            String start = null;
            do {
                ListObjects page = client.listObjects(ListObjectsRequest.builder()
                        .namespaceName(properties.namespace()).bucketName(properties.bucket())
                        .prefix(prefix).start(start).build()).getListObjects();
                for (var object : page.getObjects()) {
                    String key = object.getName();
                    Assert.state(key.startsWith(prefix), "Object outside user prefix");
                    deleteObject(key);
                }
                String next = page.getNextStartWith();
                Assert.state(next == null || (next.startsWith(prefix) && (start == null || next.compareTo(start) > 0)),
                        "Invalid OCI pagination cursor");
                start = next;
            } while (start != null);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PROFILE_IMAGE_DELETE_FAILED, e);
        }
    }

    private void deleteObject(String key) {
        try {
            client.deleteObject(DeleteObjectRequest.builder()
                    .namespaceName(properties.namespace()).bucketName(properties.bucket())
                    .objectName(key).build());
        } catch (BmcException e) {
            if (!isMissingObject(e)) {
                throw e;
            }
        }
    }

    private boolean isMissingObject(BmcException e) {
        // 버킷·권한 오류도 404일 수 있어 상태 코드만으로 파기 성공으로 처리하지 않는다.
        return e.getStatusCode() == 404 && "ObjectNotFound".equals(e.getServiceCode());
    }
}
