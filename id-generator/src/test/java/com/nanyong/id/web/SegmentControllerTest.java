package com.nanyong.id.web;

import com.nanyong.id.segment.SegmentIdService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SegmentController.class)
class SegmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SegmentIdService segmentIdService;

    @Test
    void returns_id_for_biz_tag() throws Exception {
        when(segmentIdService.nextId(eq("content"))).thenReturn(42L);
        mockMvc.perform(get("/api/id/segment").param("bizTag", "content"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(42));
    }

    @Test
    void unknown_biz_tag_returns_400() throws Exception {
        when(segmentIdService.nextId(eq("nope")))
                .thenThrow(new com.nanyong.common.exception.BusinessException(400, "unknown bizTag: nope"));
        mockMvc.perform(get("/api/id/segment").param("bizTag", "nope"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
