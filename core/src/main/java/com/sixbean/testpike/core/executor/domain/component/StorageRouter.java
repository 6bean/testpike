package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.storage.LocalStorageProvider;
import com.sixbean.testpike.common.storage.StorageProvider;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;

/**
 * <ul>
 * </ul>
 *
 */
@Component
public class StorageRouter {

    private static final Logger log = LoggerFactory.getLogger(StorageRouter.class);

    
    public static final int MODE_SYSTEM_DEFAULT = 1;
    public static final int MODE_LOCAL = 2;
    public static final int MODE_CLOUD = 3;

    
    public static final Set<String> PROVIDER_ENUM =
            Set.of(LocalStorageProvider.NAME, S3StorageProvider.NAME, AliyunOssStorageProvider.NAME);

    
    private static final long DEFAULT_TTL_MINUTES = 15;
    private static final long MAX_TTL_MINUTES = 7 * 24 * 60L;

    private final ConfigService configService;
    private final StorageProvider s3Provider;
    private final StorageProvider ossProvider;
    private final String localPublicBaseUrl;
    private final String localSignSecret;

    
    private volatile LocalStorageProvider localProvider;
    private volatile String localFingerprint;

    public StorageRouter(ConfigService configService,
                         @Qualifier("s3StorageProvider") StorageProvider s3Provider,
                         @Qualifier("aliyunOssStorageProvider") StorageProvider ossProvider,
                         @Value("${storage.local.public-base-url:http://localhost:8081/storage/files}")
                         String localPublicBaseUrl,
                         @Value("${storage.local.sign-secret:}") String localSignSecret) {
        this.configService = configService;
        this.s3Provider = s3Provider;
        this.ossProvider = ossProvider;
        this.localPublicBaseUrl = localPublicBaseUrl;
        this.localSignSecret = localSignSecret;
    }

    
    public StorageRoute route(Integer storageMode, String projectPath) {
        String prefix = normalizePrefix(projectPath);
        int mode = storageMode == null ? MODE_SYSTEM_DEFAULT : storageMode;
        return switch (mode) {
            case MODE_SYSTEM_DEFAULT -> new StorageRoute(systemProvider(), prefix);
            case MODE_LOCAL -> new StorageRoute(localProvider(), prefix);
            case MODE_CLOUD -> new StorageRoute(cloudProvider(), prefix);
            default -> throw StorageBackendRefusals.modeUnsupported(mode);
        };
    }

    
    public StorageProvider systemProvider() {
        String configured = configService.getValue("storage.provider", "local").trim();
        return switch (configured) {
            case S3StorageProvider.NAME -> s3Provider;
            case AliyunOssStorageProvider.NAME -> ossProvider;
            case LocalStorageProvider.NAME -> localProvider();
            default -> throw StorageBackendRefusals.providerInvalid(configured, providerOptions());
        };
    }

    
    private String providerOptions() {
        return String.join("/", PROVIDER_ENUM.stream().sorted().toList());
    }

    public Duration urlTtl() {
        long minutes;
        try {
            minutes = Long.parseLong(configService.getValue("storage.url-ttl", "15").trim());
        } catch (NumberFormatException e) {
            minutes = DEFAULT_TTL_MINUTES;
        }
        return Duration.ofMinutes(Math.max(1, Math.min(minutes, MAX_TTL_MINUTES)));
    }

 
    public String keyPrefix() {
        return configService.getValue("storage.key-prefix", "").trim();
    }

    
    private StorageProvider cloudProvider() {
        String configured = configService.getValue("storage.provider", "local").trim();
        return switch (configured) {
            case S3StorageProvider.NAME -> s3Provider;
            case AliyunOssStorageProvider.NAME -> ossProvider;
            case LocalStorageProvider.NAME -> {
                log.warn("project storage mode=cloud(3) but the system storage.provider=local leaves no cloud backend to land on, "
                        + "falling back to the system default (local); for cloud storage set storage.provider to "
                        + "s3 or aliyun-oss on the System Settings page");
                yield localProvider();
            }
            default -> throw StorageBackendRefusals.providerInvalid(configured, providerOptions());
        };
    }

    
    public LocalStorageProvider localProvider() {
        String root = configService.getValue("storage.local-root", "").trim();
        if (root.isEmpty()) {
            throw StorageBackendRefusals.localRootMissing();
        }
        String fingerprint = root + "|" + localSignSecret + "|" + localPublicBaseUrl;
        LocalStorageProvider current = localProvider;
        if (current == null || !fingerprint.equals(localFingerprint)) {
            synchronized (this) {
                if (localProvider == null || !fingerprint.equals(localFingerprint)) {
                    localProvider = new LocalStorageProvider(root, localPublicBaseUrl, localSignSecret);
                    localFingerprint = fingerprint;
                }
                current = localProvider;
            }
        }
        return current;
    }

    
    private String normalizePrefix(String projectPath) {
        if (projectPath == null || projectPath.isBlank()) {
            return "";
        }
        String trimmed = projectPath.replaceAll("^/+|/+$", "").trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        for (String segment : trimmed.split("/")) {
            if (segment.equals("..") || segment.isBlank()) {
                throw StorageBackendRefusals.pathInvalid(projectPath);
            }
        }
        return trimmed;
    }
}
