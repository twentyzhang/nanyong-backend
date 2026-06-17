package com.nanyong.id.segment;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * 号段缓冲 + 双 buffer 预加载。
 * 热路径用 AtomicLong 无锁自增；切换/加载走锁；消耗到约 10% 时异步预加载下一段。
 */
public class SegmentIdService {

    /** 剩余低于 step 的该比例时预加载（Leaf 风格：idle < 0.9*step 即消耗>10%）。 */
    private static final double PRELOAD_FACTOR = 0.9;

    private final SegmentAllocator allocator;
    private final Executor preloadExecutor;
    private final ConcurrentHashMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    public SegmentIdService(SegmentAllocator allocator, Executor preloadExecutor) {
        this.allocator = allocator;
        this.preloadExecutor = preloadExecutor;
    }

    public long nextId(String bizTag) {
        SegmentBuffer buffer = buffers.computeIfAbsent(bizTag, this::initBuffer);
        for (int attempt = 0; attempt < 5; attempt++) {
            Segment current = buffer.current();
            long v = current.value.getAndIncrement();
            if (v <= current.max) {
                maybePreload(buffer, current, v);
                return v;
            }
            switchOrLoad(buffer);
        }
        throw new IllegalStateException("failed to allocate id for bizTag=" + bizTag);
    }

    private SegmentBuffer initBuffer(String bizTag) {
        SegmentBuffer buffer = new SegmentBuffer(bizTag);
        buffer.segments[0] = new Segment(allocator.nextSegment(bizTag));
        return buffer;
    }

    /** 消耗过 10% 且备用槽未就绪时，异步取下一段填入备用槽。 */
    private void maybePreload(SegmentBuffer buffer, Segment current, long v) {
        if (buffer.nextReady) {
            return;
        }
        if ((current.max - v) >= PRELOAD_FACTOR * current.step) {
            return; // 还没消耗到 10%
        }
        if (!buffer.preloading.compareAndSet(false, true)) {
            return; // 已有预加载在途
        }
        int targetSlot = 1 - buffer.currentPos;
        preloadExecutor.execute(() -> {
            try {
                buffer.segments[targetSlot] = new Segment(allocator.nextSegment(buffer.bizTag));
                buffer.nextReady = true;
            } finally {
                buffer.preloading.set(false);
            }
        });
    }

    /** 当前段用尽：切到已就绪的备用槽；若未就绪则同步加载后切换。 */
    private void switchOrLoad(SegmentBuffer buffer) {
        buffer.switchLock.lock();
        try {
            Segment current = buffer.current();
            if (current.value.get() <= current.max) {
                return; // 其他线程已切换，当前段仍可用
            }
            if (buffer.nextReady) {
                buffer.currentPos = 1 - buffer.currentPos;
                buffer.nextReady = false;
            } else {
                int targetSlot = 1 - buffer.currentPos;
                buffer.segments[targetSlot] = new Segment(allocator.nextSegment(buffer.bizTag));
                buffer.currentPos = targetSlot;
            }
        } finally {
            buffer.switchLock.unlock();
        }
    }
}
