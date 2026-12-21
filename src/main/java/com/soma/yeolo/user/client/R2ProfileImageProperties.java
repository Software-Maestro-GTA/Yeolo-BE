package com.soma.yeolo.user.client;

import java.net.URI;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

@ConfigurationProperties("profile-image.r2")
public record R2ProfileImageProperties(
        String accountId, String bucket, String accessKeyId, String secretAccessKey,
        boolean privateConfirmed, String baseUrl, String keyPrefix) {

    public R2ProfileImageProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
        keyPrefix = keyPrefix == null ? "" : keyPrefix.strip().replaceAll("^/+|/+$", "");
    }

    /** stub에서는 R2 인증을 사용하지 않는다. 공개 도시 이미지 버킷과 프로필 버킷은 분리한다. */
    public void validate() {
        Assert.isTrue(accountId != null && accountId.matches("[0-9a-f]{32}"), "Invalid PROFILE_IMAGE_R2_ACCOUNT_ID");
        Assert.isTrue(bucket != null && bucket.matches("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]"),
                "Invalid PROFILE_IMAGE_R2_BUCKET");
        Assert.isTrue(!bucket.equals("yeolo-location-images"), "Cannot use the public location image bucket");
        // R2의 S3 API는 버킷의 공개 도메인·삭제 잠금 상태를 제공하지 않는다.
        Assert.isTrue(privateConfirmed, "Confirm the profile bucket is private and unlocked before enabling R2");
        Assert.hasText(accessKeyId, "PROFILE_IMAGE_R2_ACCESS_KEY_ID is required");
        Assert.hasText(secretAccessKey, "PROFILE_IMAGE_R2_SECRET_ACCESS_KEY is required");
        URI origin = URI.create(baseUrl);
        Assert.isTrue(origin.getHost() != null && origin.getUserInfo() == null
                        && origin.getQuery() == null && origin.getFragment() == null && origin.getPath().isEmpty()
                        && ("https".equals(origin.getScheme()) || "http".equals(origin.getScheme())),
                "PROFILE_IMAGE_BASE_URL must be the public HTTP(S) origin of the API");
        Assert.isTrue(keyPrefix.isEmpty() || keyPrefix.matches("[a-zA-Z0-9_-]+(/[a-zA-Z0-9_-]+)*"),
                "Invalid PROFILE_IMAGE_KEY_PREFIX");
    }

    public String imageUrl(UUID userId, String fileName) {
        return baseUrl + "/api/profile-images/" + userId + "/" + fileName;
    }

    String userPrefix(UUID userId) {
        return (keyPrefix.isEmpty() ? "" : keyPrefix + "/") + userId + "/";
    }

    @Override
    public String toString() {
        return "R2ProfileImageProperties[bucket=" + bucket + "]";
    }
}
