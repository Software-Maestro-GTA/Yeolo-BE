package com.soma.yeolo.user.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.ProfileImage;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

class R2ProfileImageStorageTest {

    private static final String ACCOUNT = "0123456789abcdef0123456789abcdef";
    private final S3Client client = mock(S3Client.class);
    private final UUID user = UUID.randomUUID();
    private final String prefix = "photos/" + user + "/";
    private final ProfileImage image = ProfileImage.of("RIFF1234WEBP".getBytes(), 32);
    private final R2ProfileImageProperties config = new R2ProfileImageProperties(
            ACCOUNT, "profiles", "test-id", "test-secret", true, "https://api.test/", "/photos/");
    private final R2ProfileImageStorage storage = new R2ProfileImageStorage(
            client, config, new ProfileImageProperties("r2", 32));

    private ListObjectsV2Response page(String next, String... keys) {
        return ListObjectsV2Response.builder().isTruncated(next != null).nextContinuationToken(next)
                .contents(Arrays.stream(keys).map(key -> S3Object.builder().key(key).build()).toList()).build();
    }

    @Test
    void uploadUsesValidatedTypeAndUniqueKey() throws Exception {
        config.validate();
        assertThat(config.toString()).doesNotContain("test-id", "test-secret");
        String url = storage.store(user, image);
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        var body = ArgumentCaptor.forClass(RequestBody.class);
        verify(client).putObject(request.capture(), body.capture());
        var put = request.getValue();
        assertThat(put.bucket()).isEqualTo("profiles");
        assertThat(put.key()).startsWith(prefix).endsWith(".webp");
        assertThat(put.contentType()).isEqualTo("image/webp");
        assertThat(put.ifNoneMatch()).isEqualTo("*");
        assertThat(body.getValue().contentStreamProvider().newStream().readAllBytes()).isEqualTo(image.content());
        assertThat(url).isEqualTo("https://api.test/api/profile-images/" + user + "/"
                + put.key().substring(prefix.length()));
        assertThat(storage.store(user, image)).isNotEqualTo(url);
    }

    @Test
    void emptyPrefixKeepsUserBoundary() {
        var properties = new R2ProfileImageProperties(ACCOUNT, "profiles", "id", "key", true,
                "https://api.test", "");
        properties.validate();
        assertThat(properties.userPrefix(user)).isEqualTo(user + "/");
    }

    @Test
    void rejectsMissingOriginUnsafePrefixAndInvalidCredentials() {
        for (var properties : new R2ProfileImageProperties[]{
                new R2ProfileImageProperties(ACCOUNT, "profiles", "id", "key", true, "", "photos"),
                new R2ProfileImageProperties(ACCOUNT, "profiles", "id", "key", true, "https://api.test", "../"),
                new R2ProfileImageProperties("evil.test/", "profiles", "id", "key", true, "https://api.test", ""),
                new R2ProfileImageProperties(ACCOUNT, "profiles", "id", "", true, "https://api.test", "")}) {
            assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsUnconfirmedAndPublicLocationBucketsBeforeNetworkAccess() {
        for (var properties : new R2ProfileImageProperties[]{
                new R2ProfileImageProperties(ACCOUNT, "profiles", "id", "key", false, "https://api.test", ""),
                new R2ProfileImageProperties(ACCOUNT, "yeolo-location-images", "id", "key", true,
                        "https://api.test", "")}) {
            var invalid = new R2ProfileImageStorage(client, properties, new ProfileImageProperties("r2", 32));
            assertThatThrownBy(invalid::verifyBucket).isInstanceOf(IllegalArgumentException.class);
        }
        verify(client, never()).headBucket(any(HeadBucketRequest.class));
    }

    @Test
    void uploadFailuresAreReported() {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(new IllegalStateException());
        assertThatThrownBy(() -> storage.store(user, image)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_UPLOAD_FAILED);
    }

    @Test
    void oversizedOrInvalidContentIsNeverServed() {
        for (byte[] bytes : new byte[][]{new byte[33], "not a photo".getBytes()}) {
            when(client.getObject(any(GetObjectRequest.class))).thenReturn(
                    new ResponseInputStream<>(GetObjectResponse.builder().build(), new ByteArrayInputStream(bytes)));
            assertThatThrownBy(() -> storage.read(user, "x.png")).isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_READ_FAILED);
        }
    }

    @Test
    void withdrawalDeletesEveryPageFromTheSameUser() {
        String next = "opaque-token";
        when(client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(page(next, prefix + "a", prefix + "b"), page(null, prefix + "c"));
        storage.deleteAll(user);
        var requests = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(client, times(2)).listObjectsV2(requests.capture());
        assertThat(requests.getAllValues()).extracting(ListObjectsV2Request::prefix).containsOnly(prefix);
        assertThat(requests.getAllValues()).extracting(ListObjectsV2Request::continuationToken).containsExactly(null, next);
        var deleted = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client, times(3)).deleteObject(deleted.capture());
        assertThat(deleted.getAllValues()).extracting(DeleteObjectRequest::key)
                .containsExactly(prefix + "a", prefix + "b", prefix + "c");
    }

    @Test
    void missingOrRepeatedContinuationTokenIsAnError() {
        when(client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().isTruncated(true).build(), page("duplicate"));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
        }
    }

    @Test
    void emptyListIsSafeAndOtherUsersAreNeverDeleted() {
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(page(null), page(null, "photos/other/a"));
        storage.deleteAll(user);
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
        verify(client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void missingObjectIsIdempotentButMissingBucketIsAnError() {
        var missing = NoSuchKeyException.builder().statusCode(404).build();
        var denied = NoSuchBucketException.builder().statusCode(404).build();
        when(client.getObject(any(GetObjectRequest.class))).thenThrow(missing, denied);
        assertThat(storage.read(user, "a")).isEmpty();
        assertThatThrownBy(() -> storage.read(user, "a")).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_READ_FAILED);
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(page(null, prefix + "a"));
        when(client.deleteObject(any(DeleteObjectRequest.class))).thenThrow(missing, denied);
        storage.deleteAll(user);
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
    }

    @Test
    void deletionFailuresAreReported() {
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(page(null, prefix + "a"));
        when(client.deleteObject(any(DeleteObjectRequest.class))).thenThrow(new IllegalStateException());
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
    }
}
