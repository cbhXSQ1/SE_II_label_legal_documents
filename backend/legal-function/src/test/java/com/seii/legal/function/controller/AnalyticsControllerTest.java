package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.service.AnalyticsAppService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AnalyticsControllerTest {

    private final AnalyticsAppService service = mock(AnalyticsAppService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new AnalyticsController(service))
            .build();

    @Test
    void teachingEndpointPassesAuthorizationHeaderAndQueryParameters() throws Exception {
        when(service.teaching("Bearer token", "c1", "u5", "e1"))
                .thenReturn(AppResult.fail("stub"));

        mockMvc.perform(get("/app/analytics/teaching")
                        .header("Authorization", "Bearer token")
                        .param("classId", "c1")
                        .param("studentId", "u5")
                        .param("exerciseId", "e1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("stub"));

        verify(service).teaching("Bearer token", "c1", "u5", "e1");
    }

    @Test
    void teachingEndpointAllowsOptionalFilters() throws Exception {
        when(service.teaching("Bearer token", null, null, null))
                .thenReturn(AppResult.fail("stub"));

        mockMvc.perform(get("/app/analytics/teaching")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));

        verify(service).teaching("Bearer token", null, null, null);
    }

    @Test
    void annotationEndpointPassesOptionalTaskId() throws Exception {
        when(service.annotation("Bearer token", "t1")).thenReturn(AppResult.fail("stub"));
        when(service.annotation("Bearer token", null)).thenReturn(AppResult.fail("stub"));

        mockMvc.perform(get("/app/analytics/annotation")
                        .header("Authorization", "Bearer token")
                        .param("taskId", "t1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(get("/app/analytics/annotation")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk());

        verify(service).annotation("Bearer token", "t1");
        verify(service).annotation("Bearer token", null);
    }

    @Test
    void annotationMeEndpointUsesAuthorizationHeader() throws Exception {
        when(service.annotationMe("Bearer token")).thenReturn(AppResult.fail("stub"));

        mockMvc.perform(get("/app/analytics/annotation/me")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));

        verify(service).annotationMe("Bearer token");
    }
}
