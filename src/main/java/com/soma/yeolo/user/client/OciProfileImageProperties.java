package com.soma.yeolo.user.client;

import java.net.URI;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

@ConfigurationProperties("profile-image.oci")
public record OciProfileImageProperties(
        String namespace, String bucket, String region, String baseUrl, String keyPrefix,
        Auth auth, String configFile, String configProfile) {

    public enum Auth { INSTANCE_PRINCIPAL, CONFIG_FILE }

    public OciProfileImageProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
        keyPrefix = keyPrefix == null ? "" : keyPrefix.strip().replaceAll("^/+|/+$", "");
    }

    /** stub으로 실행할 때는 OCI 설정과 인증이 필요 없다. */
    public void validate() {
        Assert.hasText(namespace, "PROFILE_IMAGE_OCI_NAMESPACE is required");
        Assert.hasText(bucket, "PROFILE_IMAGE_OCI_BUCKET is required");
        Assert.hasText(region, "PROFILE_IMAGE_OCI_REGION is required");
        Assert.notNull(auth, "PROFILE_IMAGE_OCI_AUTH is required");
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
}
