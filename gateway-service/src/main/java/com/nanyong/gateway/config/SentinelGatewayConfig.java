package com.nanyong.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.SentinelGatewayFilter;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.exception.SentinelGatewayBlockExceptionHandler;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.result.view.ViewResolver;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 把 login/register 聚合为一个 API 组并限 5 QPS；触发限流由 RateLimitBlockHandler 统一返回 429。
 * 注意：必须显式注册 SentinelGatewayFilter（SC Gateway 适配器过滤器）与对应的 block 异常处理器——
 * spring-cloud-starter-alibaba-sentinel 仅自动注册通用的 SentinelWebFluxFilter，不会评估 GatewayFlowRule。
 */
@Configuration
public class SentinelGatewayConfig {

    private static final String AUTH_WRITE_API = "user-auth-write";

    private final List<ViewResolver> viewResolvers;
    private final ServerCodecConfigurer serverCodecConfigurer;

    public SentinelGatewayConfig(ObjectProvider<List<ViewResolver>> viewResolversProvider,
                                 ServerCodecConfigurer serverCodecConfigurer) {
        this.viewResolvers = viewResolversProvider.getIfAvailable(Collections::emptyList);
        this.serverCodecConfigurer = serverCodecConfigurer;
    }

    /** SC Gateway 适配器过滤器：按 API 定义 + GatewayFlowRule 拦截，优先级最高。 */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public GlobalFilter sentinelGatewayFilter() {
        return new SentinelGatewayFilter();
    }

    /** 限流被拦截抛 BlockException，由此处理器委托给 GatewayCallbackManager 的自定义 block handler。 */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public SentinelGatewayBlockExceptionHandler sentinelGatewayBlockExceptionHandler() {
        return new SentinelGatewayBlockExceptionHandler(viewResolvers, serverCodecConfigurer);
    }

    @PostConstruct
    public void init() {
        Set<ApiDefinition> definitions = new HashSet<>();
        Set<ApiPredicateItem> items = new HashSet<>();
        items.add(new ApiPathPredicateItem().setPattern("/api/users/login"));
        items.add(new ApiPathPredicateItem().setPattern("/api/users/register"));
        definitions.add(new ApiDefinition(AUTH_WRITE_API).setPredicateItems(items));
        GatewayApiDefinitionManager.loadApiDefinitions(definitions);

        Set<GatewayFlowRule> rules = new HashSet<>();
        rules.add(new GatewayFlowRule(AUTH_WRITE_API)
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME)
                .setCount(5)
                .setIntervalSec(1));
        GatewayRuleManager.loadRules(rules);

        GatewayCallbackManager.setBlockHandler(new RateLimitBlockHandler());
    }
}
