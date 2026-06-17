package com.nanyong.id.segment;

/** 一个号段区间：[start, max] 闭区间，step 为步长。 */
public record SegmentRange(long start, long max, int step) {
}
