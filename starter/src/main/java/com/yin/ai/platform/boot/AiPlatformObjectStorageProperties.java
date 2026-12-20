package com.yin.ai.platform.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MinIO / S3-compatible object storage connection settings.
 *
 * <p>Disabled by default because object storage is an optional runtime dependency.
 * Access credentials have no defaults and must be injected from environment variables
 * or a Secret manager. The bucket is not created automatically; create it in MinIO or
 * provision it through infrastructure automation.</p>
 */
@ConfigurationProperties(prefix = "ai.platform.object-storage")
public class AiPlatformObjectStorageProperties {

    private boolean enabled = false;

    /** MinIO/S3-compatible endpoint, e.g. http://localhost:9000 or https://s3.example.com. */
    private String endpoint = "";

    /** Access key. Secret; inject from environment or Secret. */
    private String accessKey = "";

    /** Secret key. Secret; inject from environment or Secret. */
    private String secretKey = "";

    /** Default bucket for application objects. */
    private String bucket = "open-platform";

    /** Optional region; leave blank to let the SDK negotiate/minio default. */
    private String region = "";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getAccessKey() { return accessKey; }
    public void setAccessKey(String accessKey) { this.accessKey = accessKey; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
    public String getBucket() { return bucket; }
    public void setBucket(String bucket) { this.bucket = bucket; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
}
