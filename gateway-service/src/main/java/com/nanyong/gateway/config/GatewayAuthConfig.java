package com.nanyong.gateway.config;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.gateway.filter.AuthGatewayFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@EnableConfigurationProperties(GatewayAuthConfig.SecurityProperties.class)
public class GatewayAuthConfig {

    @ConfigurationProperties(prefix = "security")
    public static class SecurityProperties {
        private List<String> whitelist = List.of();
        public List<String> getWhitelist() { return whitelist; }
        public void setWhitelist(List<String> whitelist) { this.whitelist = whitelist; }
    }

    @Bean
    public JwtService jwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-ttl-seconds}") long accessTtl,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl) {
        return new JwtService(secret, accessTtl, refreshTtl);
    }

    @Bean
    public AuthGatewayFilter authGatewayFilter(
            JwtService jwtService,
            SecurityProperties props,
            @Value("${nanyong.internal.secret}") String internalSecret) {
        return new AuthGatewayFilter(jwtService, props.getWhitelist(), internalSecret);
    }
}
