package com.soma.yeolo.user.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.objectstorage.ObjectStorage;
import com.oracle.bmc.objectstorage.model.Bucket;
import com.oracle.bmc.objectstorage.model.ListObjects;
import com.oracle.bmc.objectstorage.model.ObjectSummary;
import com.oracle.bmc.objectstorage.requests.DeleteObjectRequest;
import com.oracle.bmc.objectstorage.requests.ListObjectsRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import com.oracle.bmc.objectstorage.responses.GetBucketResponse;
import com.oracle.bmc.objectstorage.responses.GetObjectResponse;
import com.oracle.bmc.objectstorage.responses.ListObjectsResponse;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.ProfileImage;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OciProfileImageStorageTest {

    private final ObjectStorage client = mock(ObjectStorage.class);
    private final UUID user = UUID.randomUUID();
    private final String prefix = "photos/" + user + "/";
    private final ProfileImage image = ProfileImage.of("RIFF1234WEBP".getBytes(), 32);
    private final OciProfileImageProperties config = new OciProfileImageProperties(
            "ns", "profiles", "ap-seoul-1", "https://api.test/", "/photos/",
            OciProfileImageProperties.Auth.INSTANCE_PRINCIPAL, "", "DEFAULT");
    private final OciProfileImageStorage storage = new OciProfileImageStorage(
            client, config, new ProfileImageProperties("oci", 32));

    private void bucket(Bucket.PublicAccessType access, Bucket.Versioning versioning) {
        when(client.getBucket(any())).thenReturn(GetBucketResponse.builder().bucket(
                Bucket.builder().publicAccessType(access).versioning(versioning).build()).build());
    }

    private ListObjectsResponse page(String next, String... keys) {
        return ListObjectsResponse.builder().listObjects(ListObjects.builder().nextStartWith(next)
                .objects(Arrays.stream(keys).map(key -> ObjectSummary.builder().name(key).build()).toList())
                .build()).build();
    }

    @Test
    void uploadUsesValidatedTypeAndUniqueKey() throws Exception {
        config.validate();
        String url = storage.store(user, image);
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(request.capture());
        var put = request.getValue();
        assertThat(put.getNamespaceName()).isEqualTo("ns");
        assertThat(put.getBucketName()).isEqualTo("profiles");
        assertThat(put.getObjectName()).startsWith(prefix).endsWith(".webp");
        assertThat(put.getContentType()).isEqualTo("image/webp");
        assertThat(put.getPutObjectBody().readAllBytes()).isEqualTo(image.content());
        assertThat(url).isEqualTo("https://api.test/api/profile-images/" + user + "/"
                + put.getObjectName().substring(prefix.length()));
        assertThat(storage.store(user, image)).isNotEqualTo(url);
    }

    @Test
    void emptyPrefixKeepsUserBoundary() {
        var properties = new OciProfileImageProperties("ns", "profiles", "ap-seoul-1",
                "https://api.test", "", config.auth(), "", "DEFAULT");
        properties.validate();
        assertThat(properties.userPrefix(user)).isEqualTo(user + "/");
    }

    @Test
    void rejectsMissingOriginAndUnsafePrefix() {
        for (var properties : new OciProfileImageProperties[]{
                new OciProfileImageProperties("ns", "p", "r", "", "photos", config.auth(), "", ""),
                new OciProfileImageProperties("ns", "p", "r", "https://api.test", "../", config.auth(), "", "")}) {
            assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsPublicAndVersionedBuckets() {
        bucket(Bucket.PublicAccessType.ObjectRead, Bucket.Versioning.Disabled);
        assertThatThrownBy(storage::verifyBucket).isInstanceOf(IllegalStateException.class);
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Enabled);
        assertThatThrownBy(storage::verifyBucket).isInstanceOf(IllegalStateException.class);
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Suspended);
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
        verify(client, never()).listObjects(any());
    }

    @Test
    void uploadFailuresAreReported() {
        when(client.putObject(any())).thenThrow(new IllegalStateException());
        assertThatThrownBy(() -> storage.store(user, image)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_UPLOAD_FAILED);
    }

    @Test
    void oversizedOrInvalidContentIsNeverServed() {
        for (byte[] bytes : new byte[][]{new byte[33], "not a photo".getBytes()}) {
            when(client.getObject(any())).thenReturn(GetObjectResponse.builder()
                    .inputStream(new ByteArrayInputStream(bytes)).build());
            assertThatThrownBy(() -> storage.read(user, "x.png")).isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_READ_FAILED);
        }
    }

    @Test
    void withdrawalDeletesEveryPageFromTheSameUser() {
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Disabled);
        String next = prefix + "c";
        when(client.listObjects(any())).thenReturn(page(next, prefix + "a", prefix + "b"), page(null, next));
        storage.deleteAll(user);
        var requests = ArgumentCaptor.forClass(ListObjectsRequest.class);
        verify(client, times(2)).listObjects(requests.capture());
        assertThat(requests.getAllValues()).extracting(ListObjectsRequest::getPrefix).containsOnly(prefix);
        assertThat(requests.getAllValues()).extracting(ListObjectsRequest::getStart).containsExactly(null, next);
        var deleted = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client, times(3)).deleteObject(deleted.capture());
        assertThat(deleted.getAllValues()).extracting(DeleteObjectRequest::getObjectName)
                .containsExactly(prefix + "a", prefix + "b", next);
    }

    @Test
    void emptyListIsSafeAndOtherUsersAreNeverDeleted() {
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Disabled);
        when(client.listObjects(any())).thenReturn(page(null), page(null, "photos/other/a"));
        storage.deleteAll(user);
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
        verify(client, never()).deleteObject(any());
    }

    @Test
    void missingObjectIsIdempotentButMissingBucketIsAnError() {
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Disabled);
        var missing = new BmcException(404, "ObjectNotFound", "missing", "test");
        var denied = new BmcException(404, "BucketNotFound", "denied", "test");
        when(client.getObject(any())).thenThrow(missing, denied);
        assertThat(storage.read(user, "a")).isEmpty();
        assertThatThrownBy(() -> storage.read(user, "a")).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_READ_FAILED);
        when(client.listObjects(any())).thenReturn(page(null, prefix + "a"));
        when(client.deleteObject(any())).thenThrow(missing, denied);
        storage.deleteAll(user);
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
    }

    @Test
    void deletionFailuresAreReported() {
        bucket(Bucket.PublicAccessType.NoPublicAccess, Bucket.Versioning.Disabled);
        when(client.listObjects(any())).thenReturn(page(null, prefix + "a"));
        when(client.deleteObject(any())).thenThrow(new IllegalStateException());
        assertThatThrownBy(() -> storage.deleteAll(user)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PROFILE_IMAGE_DELETE_FAILED);
    }
}
