package com.nanyong.user.id;

import com.nanyong.common.api.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "id-generator")
public interface IdGeneratorClient {
    @GetMapping("/api/id/snowflake")
    Result<Long> nextSnowflake();
}
