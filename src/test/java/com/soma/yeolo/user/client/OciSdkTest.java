package com.soma.yeolo.user.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.oracle.bmc.objectstorage.ObjectStorage;
import com.soma.yeolo.global.config.OciStorageConfig;
import com.soma.yeolo.user.domain.ProfileImage;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 실제 SDK의 서명, HTTP 구현과 JSON 매핑을 임시 키와 루프백 서버로 검증한다. */
class OciSdkTest {

    @Test
    void signedRequestsRoundTrip(@TempDir Path dir) throws Exception {
        var privateKey = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate();
        Path key = Files.writeString(dir.resolve("test.pem"), "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(privateKey.getEncoded()) + "\n-----END PRIVATE KEY-----\n");
        Path profile = Files.writeString(dir.resolve("config"), """
                [TEST]
                user=ocid1.user.oc1..test
                fingerprint=aa:bb
                tenancy=ocid1.tenancy.oc1..test
                region=ap-seoul-1
                key_file=%s
                """.formatted(key));
        var config = new OciProfileImageProperties("ns", "profiles", "ap-seoul-1", "https://api.test",
                "photos", OciProfileImageProperties.Auth.CONFIG_FILE, profile.toString(), "TEST");
        var objects = new ConcurrentHashMap<String, byte[]>();
        var signed = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String bucket = "/n/ns/b/profiles";
        server.createContext(bucket, exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                if (auth != null && auth.startsWith("Signature ")) {
                    signed.incrementAndGet();
                }
                exchange.getResponseHeaders().set("opc-request-id", "test");
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] body = new byte[0];
                if (path.equals(bucket)) {
                    body = """
                            {"name":"profiles","namespace":"ns","publicAccessType":"NoPublicAccess","versioning":"Disabled"}
                            """.getBytes();
                } else if (path.equals(bucket + "/o")) {
                    body = """
                            {"objects":[{"name":"%s"}]}
                            """.formatted(objects.keySet().iterator().next()).getBytes();
                } else {
                    String name = path.substring((bucket + "/o/").length());
                    switch (exchange.getRequestMethod()) {
                        case "PUT" -> objects.put(name, exchange.getRequestBody().readAllBytes());
                        case "GET" -> {
                            exchange.getResponseHeaders().set("Content-Type", "image/webp");
                            body = objects.get(name);
                        }
                        case "DELETE" -> {
                            objects.remove(name);
                            exchange.sendResponseHeaders(204, -1);
                            return;
                        }
                    }
                }
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try (ObjectStorage client = new OciStorageConfig().objectStorage(config)) {
            client.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
            var storage = new OciProfileImageStorage(client, config, new ProfileImageProperties("oci", 32));
            storage.verifyBucket();
            UUID user = UUID.randomUUID();
            var image = ProfileImage.of("RIFF1234WEBP".getBytes(), 32);
            String url = storage.store(user, image);
            var photo = storage.read(user, url.substring(url.lastIndexOf('/') + 1)).orElseThrow();
            assertThat(photo.content()).isEqualTo(image.content());
            storage.deleteAll(user);
            assertThat(objects).isEmpty();
            assertThat(signed.get()).isEqualTo(6);
        } finally {
            server.stop(0);
        }
    }
}
