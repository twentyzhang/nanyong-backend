package com.nanyong.user.config;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.user.id.UserIdProvider;
import com.nanyong.user.repo.UserRepository;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.token.RefreshTokenStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class AuthConfig {

    @Bean
    public JwtService jwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-ttl-seconds}") long accessTtl,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl) {
        return new JwtService(secret, accessTtl, refreshTtl);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthService authService(
            UserRepository users,
            RefreshTokenStore refreshStore,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            UserIdProvider idProvider,
            @Value("${jwt.refresh-ttl-seconds}") long refreshTtl,
            @Value("${jwt.refresh-renew-threshold-seconds}") long renewThreshold) {
        return new AuthService(
                users, refreshStore, jwtService, passwordEncoder, idProvider, refreshTtl, renewThreshold);
    }
}
