package com.soma.yeolo.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.soma.yeolo.user.client.ProfileImageProperties;
import com.soma.yeolo.user.client.R2ProfileImageProperties;
import com.soma.yeolo.user.client.R2ProfileImageStorage;
import com.soma.yeolo.user.domain.ProfileImage;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;

/** R2용 SDK 설정으로 SigV4 서명, HTTP 본문, 목록 응답 처리를 루프백 서버에서 검증한다. */
class R2SdkTest {

    @Test
    void signedRequestsRoundTrip() throws Exception {
        var config = new R2ProfileImageProperties("0123456789abcdef0123456789abcdef", "profiles",
                "id", "secret", true, "https://api.test", "photos");
        var objects = new ConcurrentHashMap<String, byte[]>();
        var signed = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String bucket = "/profiles";
        server.createContext(bucket, exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                if (auth != null && auth.startsWith("AWS4-HMAC-SHA256 Credential=id/")
                        && auth.contains("/auto/s3/aws4_request")) {
                    signed.incrementAndGet();
                }
                byte[] body = new byte[0];
                if (exchange.getRequestMethod().equals("HEAD")) {
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                if (path.equals(bucket) || path.equals(bucket + "/")) {
                    exchange.getResponseHeaders().set("Content-Type", "application/xml");
                    body = """
                            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
                              <IsTruncated>false</IsTruncated>
                              <Contents><Key>%s</Key></Contents>
                            </ListBucketResult>
                            """.formatted(objects.keySet().iterator().next()).getBytes();
                } else {
                    String name = path.substring((bucket + "/").length());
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
        var endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try (S3Client client = R2StorageConfig.clientBuilder(config).endpointOverride(endpoint).build()) {
            var storage = new R2ProfileImageStorage(client, config, new ProfileImageProperties("r2", 32));
            storage.verifyBucket();
            UUID user = UUID.randomUUID();
            var image = ProfileImage.of("RIFF1234WEBP".getBytes(), 32);
            String url = storage.store(user, image);
            var photo = storage.read(user, url.substring(url.lastIndexOf('/') + 1)).orElseThrow();
            assertThat(photo.content()).isEqualTo(image.content());
            storage.deleteAll(user);
            assertThat(objects).isEmpty();
            assertThat(signed.get()).isEqualTo(5);
        } finally {
            server.stop(0);
        }
    }
}
