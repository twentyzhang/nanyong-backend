package com.nanyong.id.segment;

import com.nanyong.common.exception.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 从 leaf_alloc 表原子取号段：先 UPDATE 推进 max_id，再 SELECT 读回区间。 */
@Component
public class JdbcSegmentAllocator implements SegmentAllocator {

    private final JdbcTemplate jdbc;

    public JdbcSegmentAllocator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public SegmentRange nextSegment(String bizTag) {
        int updated = jdbc.update(
                "UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = ?", bizTag);
        if (updated == 0) {
            throw new BusinessException(400, "unknown bizTag: " + bizTag);
        }
        return jdbc.queryForObject(
                "SELECT max_id, step FROM leaf_alloc WHERE biz_tag = ?",
                (rs, rowNum) -> {
                    long newMax = rs.getLong("max_id");
                    int step = rs.getInt("step");
                    return new SegmentRange(newMax - step + 1, newMax, step);
                },
                bizTag);
    }
}
