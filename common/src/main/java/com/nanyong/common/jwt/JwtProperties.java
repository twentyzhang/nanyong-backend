package com.nanyong.common.jwt;

/** JWT 配置：密钥与两种令牌的有效期（秒）。 */
public class JwtProperties {
    /** HMAC-SHA256 密钥，至少 32 字节。 */
    private String secret = "change-me-please-32-bytes-minimum-secret!!";
    private long accessTtlSeconds = 1800;       // 30 分钟
    private long refreshTtlSeconds = 604800;    // 7 天

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
    public long getAccessTtlSeconds() { return accessTtlSeconds; }
    public void setAccessTtlSeconds(long v) { this.accessTtlSeconds = v; }
    public long getRefreshTtlSeconds() { return refreshTtlSeconds; }
    public void setRefreshTtlSeconds(long v) { this.refreshTtlSeconds = v; }
}
