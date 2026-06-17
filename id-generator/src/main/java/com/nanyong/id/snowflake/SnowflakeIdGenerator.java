package com.nanyong.id.snowflake;

import java.util.function.LongSupplier;

/**
 * 位分配：1 符号位 + 41 相对毫秒时间戳 + 5 机房 + 5 实例 + 12 同毫秒序列。
 * 时间源可注入，便于确定性测试时钟回拨与序列翻转。
 */
public class SnowflakeIdGenerator {

    private static final long WORKER_ID_BITS = 5L;
    private static final long DATACENTER_ID_BITS = 5L;
    private static final long SEQUENCE_BITS = 12L;

    private static final long MAX_WORKER_ID = ~(-1L << WORKER_ID_BITS);          // 31
    private static final long MAX_DATACENTER_ID = ~(-1L << DATACENTER_ID_BITS);  // 31
    private static final long SEQUENCE_MASK = ~(-1L << SEQUENCE_BITS);           // 4095

    private static final long WORKER_ID_SHIFT = SEQUENCE_BITS;                              // 12
    private static final long DATACENTER_ID_SHIFT = SEQUENCE_BITS + WORKER_ID_BITS;         // 17
    private static final long TIMESTAMP_SHIFT =
            SEQUENCE_BITS + WORKER_ID_BITS + DATACENTER_ID_BITS;                            // 22

    /** 短回拨（<= 该毫秒数）阻塞等待追平，超过则拒绝。 */
    private static final long MAX_BACKWARD_WAIT_MS = 5L;

    private final long epoch;
    private final long workerId;
    private final long datacenterId;
    private final LongSupplier timeSupplier;

    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(long epoch, long datacenterId, long workerId, LongSupplier timeSupplier) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId out of range [0," + MAX_WORKER_ID + "]");
        }
        if (datacenterId < 0 || datacenterId > MAX_DATACENTER_ID) {
            throw new IllegalArgumentException("datacenterId out of range [0," + MAX_DATACENTER_ID + "]");
        }
        this.epoch = epoch;
        this.workerId = workerId;
        this.datacenterId = datacenterId;
        this.timeSupplier = timeSupplier;
    }

    public synchronized long nextId() {
        long timestamp = timeSupplier.getAsLong();

        if (timestamp < lastTimestamp) {
            long offset = lastTimestamp - timestamp;
            if (offset <= MAX_BACKWARD_WAIT_MS) {
                timestamp = waitUntil(lastTimestamp);
            } else {
                throw new IllegalStateException(
                        "Clock moved backwards by " + offset + "ms, refusing to generate id");
            }
        }

        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0L) {                 // 同毫秒序列用尽，等到下一毫秒
                timestamp = waitUntil(lastTimestamp + 1);
            }
        } else {
            sequence = 0L;
        }

        lastTimestamp = timestamp;
        return ((timestamp - epoch) << TIMESTAMP_SHIFT)
                | (datacenterId << DATACENTER_ID_SHIFT)
                | (workerId << WORKER_ID_SHIFT)
                | sequence;
    }

    private long waitUntil(long targetMillis) {
        long ts = timeSupplier.getAsLong();
        while (ts < targetMillis) {
            ts = timeSupplier.getAsLong();
        }
        return ts;
    }
}
