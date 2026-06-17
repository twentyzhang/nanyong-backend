package com.nanyong.id.segment;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SegmentIdServiceTest {

    /** 假 allocator：每个 bizTag 维护自己的 max，按 step 顺序发段，并记录调用次数。 */
    static class FakeAllocator implements SegmentAllocator {
        private final int step;
        private final ConcurrentHashMap<String, Long> max = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, AtomicInteger> calls = new ConcurrentHashMap<>();

        FakeAllocator(int step) {
            this.step = step;
        }

        @Override
        public synchronized SegmentRange nextSegment(String bizTag) {
            calls.computeIfAbsent(bizTag, t -> new AtomicInteger()).incrementAndGet();
            long start = max.getOrDefault(bizTag, 0L) + 1;
            long newMax = start + step - 1;
            max.put(bizTag, newMax);
            return new SegmentRange(start, newMax, step);
        }

        int callCount(String bizTag) {
            return calls.getOrDefault(bizTag, new AtomicInteger()).get();
        }
    }

    @Test
    void produces_contiguous_increasing_ids_within_a_segment() {
        FakeAllocator alloc = new FakeAllocator(100);
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run); // 同步预加载，结果确定
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(svc.nextId("order"));
        }
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), ids);
    }

    @Test
    void switches_to_next_segment_seamlessly_across_boundary() {
        FakeAllocator alloc = new FakeAllocator(5); // 段1 [1,5]，段2 [6,10]
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ids.add(svc.nextId("c"));
        }
        // 跨段后 id 连续无缝
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L), ids);
        assertTrue(alloc.callCount("c") >= 2, "应至少取过两个号段");
    }

    @Test
    void isolates_ids_per_biz_tag() {
        FakeAllocator alloc = new FakeAllocator(10);
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        assertEquals(1L, svc.nextId("a"));
        assertEquals(1L, svc.nextId("b")); // 各 bizTag 独立
        assertEquals(2L, svc.nextId("a"));
        assertEquals(2L, svc.nextId("b"));
    }

    @Test
    void triggers_preload_after_consuming_about_ten_percent() {
        FakeAllocator alloc = new FakeAllocator(100); // 段1 [1,100]
        SegmentIdService svc = new SegmentIdService(alloc, Runnable::run);
        // 阈值：剩余 < 0.9*step（即消耗 >10%）触发预加载。step=100 → 消耗到 v=11 时触发
        for (int i = 0; i < 11; i++) {
            svc.nextId("p");
        }
        assertEquals(2, alloc.callCount("p"), "首次初始化 1 次 + 预加载 1 次");
    }

    @Test
    void concurrent_generation_has_no_duplicates() throws InterruptedException {
        FakeAllocator alloc = new FakeAllocator(50);
        ExecutorService preload = Executors.newSingleThreadExecutor();
        SegmentIdService svc = new SegmentIdService(alloc, preload);

        int threads = 16, perThread = 2000;
        Set<Long> all = ConcurrentHashMap.newKeySet();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        all.add(svc.nextId("hot"));
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdown();
        preload.shutdown();
        assertEquals(threads * perThread, all.size(), "并发取号不应有重复");
    }
}
