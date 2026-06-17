package com.nanyong.id.segment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用 H2 内存库测试号段取号 SQL（纯内存、秒级，不依赖 Docker）。
 * Testcontainers 真 MySQL 方言测试留作以后需要时再加。
 */
@JdbcTest
@Import(JdbcSegmentAllocator.class)
@TestPropertySource(properties = "spring.sql.init.mode=never") // 跳过 MySQL 方言的 schema.sql
class JdbcSegmentAllocatorTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JdbcSegmentAllocator allocator;

    @BeforeEach
    void setup() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS leaf_alloc (" +
                "biz_tag VARCHAR(64) PRIMARY KEY, max_id BIGINT NOT NULL DEFAULT 0, " +
                "step INT NOT NULL, description VARCHAR(256), " +
                "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.update("DELETE FROM leaf_alloc");
        jdbc.update("INSERT INTO leaf_alloc(biz_tag, max_id, step) VALUES ('test', 0, 100)");
    }

    @Test
    void next_segment_advances_max_id_by_step() {
        SegmentRange r1 = allocator.nextSegment("test");
        assertEquals(1, r1.start());
        assertEquals(100, r1.max());
        assertEquals(100, r1.step());

        SegmentRange r2 = allocator.nextSegment("test");
        assertEquals(101, r2.start());
        assertEquals(200, r2.max());
    }

    @Test
    void unknown_biz_tag_throws() {
        assertThrows(com.nanyong.common.exception.BusinessException.class,
                () -> allocator.nextSegment("nope"));
    }
}
