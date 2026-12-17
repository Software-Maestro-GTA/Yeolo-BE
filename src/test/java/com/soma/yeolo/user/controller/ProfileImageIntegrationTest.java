package com.soma.yeolo.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.oracle.bmc.objectstorage.ObjectStorage;
import com.oracle.bmc.objectstorage.model.Bucket;
import com.oracle.bmc.objectstorage.model.ListObjects;
import com.oracle.bmc.objectstorage.model.ObjectSummary;
import com.oracle.bmc.objectstorage.requests.DeleteObjectRequest;
import com.oracle.bmc.objectstorage.requests.GetObjectRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import com.oracle.bmc.objectstorage.responses.GetBucketResponse;
import com.oracle.bmc.objectstorage.responses.GetObjectResponse;
import com.oracle.bmc.objectstorage.responses.ListObjectsResponse;
import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.service.RefreshTokenService;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:profileImages;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "profile-image.provider=oci", "profile-image.max-bytes=5242880",
        "profile-image.oci.namespace=ns", "profile-image.oci.bucket=profiles",
        "profile-image.oci.base-url=https://api.test", "profile-image.oci.key-prefix=photos",
        "profile-image.oci.auth=instance-principal", "profile-image.oci.region=ap-seoul-1"
})
@AutoConfigureMockMvc
class ProfileImageIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RefreshTokenService sessions;
    @TestBean ObjectStorage objectStorage;

    static ObjectStorage objectStorage() {
        var client = mock(ObjectStorage.class);
        when(client.getBucket(any())).thenReturn(GetBucketResponse.builder().bucket(Bucket.builder()
                .publicAccessType(Bucket.PublicAccessType.NoPublicAccess)
                .versioning(Bucket.Versioning.Disabled).build()).build());
        return client;
    }

    @Test
    void onlyCurrentPhotoIsPublicAndWithdrawalPurgesAllPhotos() throws Exception {
        var objects = new HashMap<String, byte[]>();
        when(objectStorage.putObject(any())).thenAnswer(call -> {
            PutObjectRequest put = call.getArgument(0);
            objects.put(put.getObjectName(), put.getPutObjectBody().readAllBytes());
            return null;
        });
        when(objectStorage.getObject(any())).thenAnswer(call -> {
            GetObjectRequest get = call.getArgument(0);
            return GetObjectResponse.builder()
                    .inputStream(new ByteArrayInputStream(objects.get(get.getObjectName()))).build();
        });
        when(objectStorage.listObjects(any())).thenAnswer(call -> ListObjectsResponse.builder()
                .listObjects(ListObjects.builder().objects(objects.keySet().stream()
                        .map(key -> ObjectSummary.builder().name(key).build()).toList()).build()).build());
        when(objectStorage.deleteObject(any())).thenAnswer(call -> {
            DeleteObjectRequest delete = call.getArgument(0);
            objects.remove(delete.getObjectName());
            return null;
        });

        UUID id = users.save(User.createOAuthUser(Provider.GOOGLE, "test", null, "user", null)).getId();
        String bearer = "Bearer " + sessions.issue(id, ClientPlatform.IOS).accessToken();
        byte[] bytes = "RIFF1234WEBP".getBytes();
        String first = upload(id, bearer, bytes);
        mvc.perform(get(first)).andExpect(status().isOk()).andExpect(content().contentType("image/webp"))
                .andExpect(content().bytes(bytes)).andExpect(header().string("Cache-Control", "no-store"));
        String second = upload(id, bearer, bytes);
        assertThat(second).isNotEqualTo(first);
        mvc.perform(get(first)).andExpect(status().isNotFound());
        mvc.perform(get(second.replace(id.toString(), UUID.randomUUID().toString()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/profile-images/" + id + "/other.png")).andExpect(status().isNotFound());
        mvc.perform(get(second)).andExpect(status().isOk());
        mvc.perform(delete("/api/users/me").header("Authorization", bearer)).andExpect(status().isOk());
        mvc.perform(get(second)).andExpect(status().isNotFound());
        verify(objectStorage, times(2)).getObject(any());
        assertThat(objects).isEmpty();
    }

    private String upload(UUID id, String bearer, byte[] bytes) throws Exception {
        var result = mvc.perform(multipart(HttpMethod.PATCH, "/api/users/me/profile")
                        .file("profileImage", bytes).header("Authorization", bearer))
                .andExpect(status().isOk());
        String url = users.findById(id).orElseThrow().getProfileImageUrl();
        result.andExpect(jsonPath("$.data.user.profileImageUrl").value(url));
        assertThat(url).startsWith("https://api.test/api/profile-images/" + id + "/").endsWith(".webp");
        return url;
    }
}
