package com.soma.yeolo.global.config;

import com.oracle.bmc.ClientConfiguration;
import com.oracle.bmc.auth.AbstractAuthenticationDetailsProvider;
import com.oracle.bmc.auth.ConfigFileAuthenticationDetailsProvider;
import com.oracle.bmc.auth.InstancePrincipalsAuthenticationDetailsProvider;
import com.oracle.bmc.objectstorage.ObjectStorage;
import com.oracle.bmc.objectstorage.ObjectStorageClient;
import com.oracle.bmc.retrier.RetryConfiguration;
import com.soma.yeolo.user.client.OciProfileImageProperties;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnProperty(name = "profile-image.provider", havingValue = "oci")
public class OciStorageConfig {

    @Bean(destroyMethod = "close")
    public ObjectStorage objectStorage(OciProfileImageProperties properties) throws IOException {
        properties.validate();
        AbstractAuthenticationDetailsProvider auth = switch (properties.auth()) {
            case INSTANCE_PRINCIPAL -> InstancePrincipalsAuthenticationDetailsProvider.builder().build();
            case CONFIG_FILE -> StringUtils.hasText(properties.configFile())
                    ? new ConfigFileAuthenticationDetailsProvider(properties.configFile(), properties.configProfile())
                    : new ConfigFileAuthenticationDetailsProvider(properties.configProfile());
        };
        return ObjectStorageClient.builder()
                .region(properties.region())
                .configuration(ClientConfiguration.builder()
                        .connectionTimeoutMillis(3000)
                        .readTimeoutMillis(10000)
                        .retryConfiguration(RetryConfiguration.NO_RETRY_CONFIGURATION)
                        .build())
                .build(auth);
    }
}
