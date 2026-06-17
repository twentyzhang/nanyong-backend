package com.nanyong.id.web;

import com.nanyong.id.config.IdConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(IdController.class)
@Import(IdConfig.class)
class IdControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void single_returns_positive_id() throws Exception {
        mockMvc.perform(get("/api/id/snowflake"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isNumber());
    }

    @Test
    void batch_returns_requested_count_of_ids() throws Exception {
        mockMvc.perform(get("/api/id/snowflake/batch").param("count", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(5));
    }

    @Test
    void batch_rejects_count_over_limit() throws Exception {
        mockMvc.perform(get("/api/id/snowflake/batch").param("count", "100000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
