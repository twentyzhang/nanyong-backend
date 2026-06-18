package com.nanyong.common.security;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class InternalTokenFilterTest {

    @Test
    void should_pass_when_token_matches() throws ServletException, IOException {
        InternalTokenFilter filter = new InternalTokenFilter("s3cr3t");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/users/me");
        req.addHeader(InternalTokenFilter.HEADER, "s3cr3t");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNotNull(chain.getRequest(), "命中密钥应放行到下游");
        assertEquals(200, res.getStatus());
    }

    @Test
    void should_reject_401_when_token_missing() throws ServletException, IOException {
        InternalTokenFilter filter = new InternalTokenFilter("s3cr3t");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/users/me");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNull(chain.getRequest(), "缺密钥不应放行");
        assertEquals(401, res.getStatus());
        assertTrue(res.getContentAsString().contains("\"code\":401"));
    }

    @Test
    void should_reject_401_when_token_wrong() throws ServletException, IOException {
        InternalTokenFilter filter = new InternalTokenFilter("s3cr3t");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/users/me");
        req.addHeader(InternalTokenFilter.HEADER, "wrong");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNull(chain.getRequest());
        assertEquals(401, res.getStatus());
    }
}
