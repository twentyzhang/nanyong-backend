package com.nanyong.id.segment;

/** 取下一个号段；实现可为 DB、内存假实现等。 */
public interface SegmentAllocator {
    SegmentRange nextSegment(String bizTag);
}
