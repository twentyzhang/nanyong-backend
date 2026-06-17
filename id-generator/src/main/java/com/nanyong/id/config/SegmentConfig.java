package com.nanyong.id.config;

import com.nanyong.id.segment.SegmentAllocator;
import com.nanyong.id.segment.SegmentIdService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@Configuration
public class SegmentConfig {

    @Bean
    public SegmentIdService segmentIdService(SegmentAllocator allocator) {
        Executor preload = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "segment-preload");
            t.setDaemon(true);
            return t;
        });
        return new SegmentIdService(allocator, preload);
    }
}
