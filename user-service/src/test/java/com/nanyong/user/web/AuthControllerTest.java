package com.nanyong.user.web;

import com.nanyong.user.service.AuthException;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.service.TokenPair;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
class AuthControllerTest {

    @Autowired
    MockMvc mockMvc;
    @MockBean
    AuthService authService;

    @Test
    void register_returns_user_id() throws Exception {
        when(authService.register(eq("alice"), eq("pw123456"))).thenReturn(1001L);
        mockMvc.perform(post("/api/users/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.userId").value(1001));
    }

    @Test
    void login_returns_tokens() throws Exception {
        when(authService.login(eq("alice"), eq("pw123456")))
                .thenReturn(new TokenPair("acc", "ref"));
        mockMvc.perform(post("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("acc"))
                .andExpect(jsonPath("$.data.refreshToken").value("ref"));
    }

    @Test
    void login_bad_credentials_returns_code_401() throws Exception {
        when(authService.login(anyString(), anyString()))
                .thenThrow(new AuthException(401, "bad credentials"));
        mockMvc.perform(post("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\",\"password\":\"b\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void should_return400_when_username_blank() throws Exception {
        mockMvc.perform(post("/api/users/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"pw123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void logout_reads_user_id_header() throws Exception {
        mockMvc.perform(post("/api/users/logout").header("X-User-Id", "1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(authService).logout(1001L);
    }

    @Test
    void me_returns_real_profile() throws Exception {
        when(authService.getProfile(1001L)).thenReturn(
                new com.nanyong.user.domain.UserProfile(1001L, "alice", "Alice", java.time.Instant.EPOCH));
        mockMvc.perform(get("/api/users/me").header("X-User-Id", "1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1001))
                .andExpect(jsonPath("$.data.username").value("alice"))
                .andExpect(jsonPath("$.data.nickname").value("Alice"));
    }

    @Test
    void change_password_returns_200_and_calls_service() throws Exception {
        mockMvc.perform(post("/api/users/password").header("X-User-Id", "1001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"pw123456\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(authService).changePassword(1001L, "pw123456", "newpass123");
    }

    @Test
    void change_password_returns_400_when_newPassword_blank() throws Exception {
        mockMvc.perform(post("/api/users/password").header("X-User-Id", "1001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"pw123456\",\"newPassword\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void change_password_returns_400_when_oldPassword_blank() throws Exception {
        mockMvc.perform(post("/api/users/password").header("X-User-Id", "1001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"\",\"newPassword\":\"newpass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
