package com.nanyong.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;

import java.util.HashSet;
import java.util.Set;

/** 把 login/register 聚合为一个 API 组并限 5 QPS；注册统一限流响应。 */
@Configuration
public class SentinelGatewayConfig {

    private static final String AUTH_WRITE_API = "user-auth-write";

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
