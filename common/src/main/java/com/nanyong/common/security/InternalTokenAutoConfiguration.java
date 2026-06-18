package com.nanyong.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

/** 仅在 servlet 应用且配置了 nanyong.internal.secret 时，注册内部令牌过滤器。网关(reactive)不会加载。 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "nanyong.internal", name = "secret")
public class InternalTokenAutoConfiguration {

    @Bean
    public InternalTokenFilter internalTokenFilter(@Value("${nanyong.internal.secret}") String secret) {
        return new InternalTokenFilter(secret);
    }
}
