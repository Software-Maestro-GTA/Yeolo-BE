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
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:profileImages;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "profile-image.provider=r2", "profile-image.max-bytes=5242880",
        "profile-image.r2.account-id=0123456789abcdef0123456789abcdef", "profile-image.r2.bucket=profiles",
        "profile-image.r2.base-url=https://api.test", "profile-image.r2.key-prefix=photos",
        "profile-image.r2.private-confirmed=true", "profile-image.r2.access-key-id=test", "profile-image.r2.secret-access-key=test"
})
@AutoConfigureMockMvc
class ProfileImageIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RefreshTokenService sessions;
    @TestBean S3Client objectStorage;

    static S3Client objectStorage() {
        return mock(S3Client.class);
    }

    @Test
    void onlyCurrentPhotoIsPublicAndWithdrawalPurgesAllPhotos() throws Exception {
        var objects = new HashMap<String, byte[]>();
        when(objectStorage.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(call -> {
            PutObjectRequest put = call.getArgument(0);
            RequestBody body = call.getArgument(1);
            objects.put(put.key(), body.contentStreamProvider().newStream().readAllBytes());
            return null;
        });
        when(objectStorage.getObject(any(GetObjectRequest.class))).thenAnswer(call -> {
            GetObjectRequest get = call.getArgument(0);
            return new ResponseInputStream<>(GetObjectResponse.builder().build(),
                    new ByteArrayInputStream(objects.get(get.key())));
        });
        when(objectStorage.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(call ->
                ListObjectsV2Response.builder().isTruncated(false).contents(objects.keySet().stream()
                        .map(key -> S3Object.builder().key(key).build()).toList()).build());
        when(objectStorage.deleteObject(any(DeleteObjectRequest.class))).thenAnswer(call -> {
            DeleteObjectRequest delete = call.getArgument(0);
            objects.remove(delete.key());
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
        verify(objectStorage, times(2)).getObject(any(GetObjectRequest.class));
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
