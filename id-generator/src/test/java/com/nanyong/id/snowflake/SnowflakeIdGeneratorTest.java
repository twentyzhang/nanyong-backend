package com.nanyong.id.snowflake;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class SnowflakeIdGeneratorTest {

    private static final long EPOCH = 1704067200000L; // 2024-01-01

    @Test
    void generates_unique_and_trend_increasing_ids_with_real_clock() {
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 1, 1, System::currentTimeMillis);
        Set<Long> seen = new HashSet<>();
        long prev = -1;
        for (int i = 0; i < 100_000; i++) {
            long id = gen.nextId();
            assertTrue(id > 0, "id must be positive");
            assertTrue(seen.add(id), "id must be unique: " + id);
            assertTrue(id > prev, "id must be trend-increasing");
            prev = id;
        }
    }

    @Test
    void encodes_datacenter_and_worker_bits() {
        // 固定时间，便于解码断言
        AtomicLong clock = new AtomicLong(EPOCH + 5);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 3, 7, clock::get);
        long id = gen.nextId();
        long worker = (id >> 12) & 0x1F;        // 12 位序列后取 5 位 worker
        long datacenter = (id >> 17) & 0x1F;    // 再取 5 位机房
        long timestampDiff = id >> 22;          // 高位为相对毫秒
        assertEquals(7, worker);
        assertEquals(3, datacenter);
        assertEquals(5, timestampDiff);
    }

    @Test
    void rolls_over_to_next_millis_when_sequence_exhausted_in_same_millis() {
        // 可控时钟停在同一毫秒：12 位序列可产出 0..4095 共 4096 个，第 4097 个才会触发翻转等待
        AtomicLong clock = new AtomicLong(EPOCH + 10);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 4096; i++) {           // 填满同毫秒 12 位序列(0..4095)，不触发翻转
            ids.add(gen.nextId());
        }
        assertEquals(4096, ids.size(), "同一毫秒应能产出 4096 个不重复 id");

        clock.incrementAndGet();                   // 推进到下一毫秒
        long next = gen.nextId();
        assertTrue(ids.add(next), "跨毫秒后 id 仍唯一");
        assertEquals(EPOCH + 11 - EPOCH, next >> 22, "新 id 时间戳应为推进后的毫秒");
    }

    @Test
    void rejects_invalid_worker_or_datacenter_id() {
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 0, 32, System::currentTimeMillis));
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 32, 0, System::currentTimeMillis));
        assertThrows(IllegalArgumentException.class,
                () -> new SnowflakeIdGenerator(EPOCH, 0, -1, System::currentTimeMillis));
    }

    @Test
    void rejects_long_clock_rollback() {
        AtomicLong clock = new AtomicLong(EPOCH + 1000);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);
        gen.nextId();                              // lastTimestamp = EPOCH+1000
        clock.set(EPOCH + 900);                    // 回拨 100ms，超过容忍阈值
        assertThrows(IllegalStateException.class, gen::nextId);
    }

    @Test
    void waits_through_short_clock_rollback() {
        AtomicLong clock = new AtomicLong(EPOCH + 1000);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(EPOCH, 0, 0, clock::get);
        long first = gen.nextId();                 // lastTimestamp = EPOCH+1000
        clock.set(EPOCH + 998);                    // 短回拨 2ms（<=5ms，应等待）
        // 另一线程推进时钟越过 lastTimestamp，模拟时间自然前进
        Thread mover = new Thread(() -> {
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            clock.set(EPOCH + 1001);
        });
        mover.start();
        long second = gen.nextId();                // 应阻塞到时钟追平后返回
        assertTrue(second > first, "等待后产出的 id 应更大");
    }
}
