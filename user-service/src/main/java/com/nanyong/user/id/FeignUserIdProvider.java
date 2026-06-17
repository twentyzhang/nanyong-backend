package com.nanyong.user.id;

import com.nanyong.common.api.Result;
import org.springframework.stereotype.Component;

@Component
public class FeignUserIdProvider implements UserIdProvider {

    private final IdGeneratorClient client;

    public FeignUserIdProvider(IdGeneratorClient client) {
        this.client = client;
    }

    @Override
    public long nextUserId() {
        Result<Long> r = client.nextSnowflake();
        if (r == null || r.getData() == null) {
            throw new IllegalStateException("id-generator returned no id");
        }
        return r.getData();
    }
}
