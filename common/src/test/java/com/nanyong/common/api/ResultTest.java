package com.nanyong.common.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ResultTest {

    @Test
    void ok_wraps_data_with_success_code() {
        Result<String> r = Result.ok("pong");
        assertEquals(200, r.getCode());
        assertEquals("ok", r.getMessage());
        assertEquals("pong", r.getData());
    }

    @Test
    void fail_carries_code_and_message_with_null_data() {
        Result<String> r = Result.fail(500, "boom");
        assertEquals(500, r.getCode());
        assertEquals("boom", r.getMessage());
        assertEquals(null, r.getData());
    }
}
