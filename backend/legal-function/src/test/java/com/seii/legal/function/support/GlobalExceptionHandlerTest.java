package com.seii.legal.function.support;

import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.result.AppResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void authExceptionReturns401WithAppResult() throws Exception {
        mockMvc.perform(get("/test/auth-error"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("登录已失效，请重新登录"));
    }

    @Test
    void missingAuthorizationHeaderReturns401() throws Exception {
        mockMvc.perform(get("/test/require-auth"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("登录已失效，请重新登录"));
    }

    @Test
    void businessExceptionRemainsHttp200() throws Exception {
        mockMvc.perform(get("/test/biz-error"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("业务校验失败"));
    }

    @Test
    void unknownRouteReturns404InsteadOfBusiness200() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/missing");
        ResponseEntity<AppResult<Void>> response = handler.handleNotFound(
                new NoHandlerFoundException("GET", "/missing", HttpHeaders.EMPTY), request);

        assertEquals(404, response.getStatusCode().value());
        assertEquals(false, response.getBody().success());
        assertEquals("接口不存在", response.getBody().message());
    }

    @Test
    void missingStaticResourceReturns404() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/not-found");
        ResponseEntity<AppResult<Void>> response = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "/app/not-found"), request);

        assertEquals(404, response.getStatusCode().value());
        assertEquals("接口不存在", response.getBody().message());
    }

    @Test
    void unsupportedMethodReturns405() throws Exception {
        mockMvc.perform(post("/test/only-get"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("请求方法不允许"));
    }

    @RestController
    static class DummyController {
        @GetMapping("/test/auth-error")
        public void authError() {
            throw new AuthException("登录已失效，请重新登录");
        }

        @GetMapping("/test/require-auth")
        public String requireAuth(@RequestHeader("Authorization") String credential) {
            return credential;
        }

        @GetMapping("/test/biz-error")
        public void bizError() {
            throw new BusinessException("业务校验失败");
        }

        @GetMapping("/test/only-get")
        public String onlyGet() {
            return "ok";
        }
    }
}
