package com.nanyong.id.segment;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** 某个 bizTag 的双 buffer：两个槽轮换，nextReady 表示备用槽已就绪。 */
class SegmentBuffer {
    final String bizTag;
    final Segment[] segments = new Segment[2];
    volatile int currentPos = 0;
    volatile boolean nextReady = false;
    /** 预加载在途标记，避免重复触发。 */
    final AtomicBoolean preloading = new AtomicBoolean(false);
    /** 切换号段时的互斥锁。 */
    final ReentrantLock switchLock = new ReentrantLock();

    SegmentBuffer(String bizTag) {
        this.bizTag = bizTag;
    }

    Segment current() {
        return segments[currentPos];
    }
}
