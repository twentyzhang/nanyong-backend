package com.nanyong.id.web;

import com.nanyong.common.api.Result;
import com.nanyong.common.exception.BusinessException;
import com.nanyong.id.snowflake.SnowflakeIdGenerator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/id")
public class IdController {

    private static final int MAX_BATCH = 1000;

    private final SnowflakeIdGenerator generator;

    public IdController(SnowflakeIdGenerator generator) {
        this.generator = generator;
    }

    @GetMapping("/snowflake")
    public Result<Long> next() {
        return Result.ok(generator.nextId());
    }

    @GetMapping("/snowflake/batch")
    public Result<List<Long>> batch(@RequestParam(defaultValue = "1") int count) {
        if (count < 1 || count > MAX_BATCH) {
            throw new BusinessException(400, "count must be in [1," + MAX_BATCH + "]");
        }
        List<Long> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(generator.nextId());
        }
        return Result.ok(ids);
    }
}
