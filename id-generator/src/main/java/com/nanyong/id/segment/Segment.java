package com.nanyong.id.segment;

import java.util.concurrent.atomic.AtomicLong;

/** 单个号段：value 为下一个待发放的 id（含），max 为本段上限（含）。 */
class Segment {
    final AtomicLong value;
    final long max;
    final int step;

    Segment(SegmentRange range) {
        this.value = new AtomicLong(range.start());
        this.max = range.max();
        this.step = range.step();
    }

    /** 剩余可发放数量（用于判断是否触发预加载）。 */
    long idle() {
        return max - value.get() + 1;
    }
}
