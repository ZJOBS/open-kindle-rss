package com.openkindlerss.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = GlobalApiExceptionHandlerTest.TestController.class)
@Import({
    GlobalApiExceptionHandler.class,
    RequestIdFilter.class,
    SecurityHeadersFilter.class,
    GlobalApiExceptionHandlerTest.TestController.class
})
class GlobalApiExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void validationFailureUsesEnvelopeAndMatchingRequestId() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.message").value("Request validation failed"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String requestId = body.path("error").path("requestId").asText();
        assertThat(requestId).isNotBlank().isEqualTo(result.getResponse().getHeader(RequestIdFilter.HEADER_NAME));
    }

    @Test
    void apiExceptionUsesDeclaredStatusAndRetryability() throws Exception {
        mockMvc.perform(get("/api/v1/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONFLICT"))
                .andExpect(jsonPath("$.error.message").value("Resource already exists"))
                .andExpect(jsonPath("$.error.retryable").value(false));

        mockMvc.perform(get("/api/v1/test/rate-limited"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.error.retryable").value(true));
    }

    @Test
    void rateLimitedApiExceptionCanSetRetryAfterHeader() throws Exception {
        mockMvc.perform(get("/api/v1/test/rate-limited-retry-after"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.error.retryable").value(true));
    }

    @Test
    void malformedJsonDoesNotExposeParserDetails() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.error.message").value("Request is malformed"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("JsonParseException", "Unexpected end-of-input", "at [Source");
    }

    @Test
    void unexpectedExceptionReturnsGenericServerErrorWithoutInternalDetail() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.error.retryable").value(false))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("secret internal detail", "IllegalStateException", "java.lang");
    }

    @Test
    void unknownPathReturnsNotFoundEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/test/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());
    }

    @Test
    void unsupportedContentTypeReturnsEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/test/validate")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{\"name\":\"ok\"}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unsupportedMethodReturnsEnvelope() throws Exception {
        mockMvc.perform(delete("/api/v1/test/ok"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void responsesCarrySecurityHeadersAndApiResponsesAreNotCached() throws Exception {
        mockMvc.perform(get("/api/v1/test/ok"))
                .andExpect(status().isOk())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void requestIdIsExposedInHeaderAndMdcThenCleared() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/test/request-id"))
                .andExpect(status().isOk())
                .andReturn();

        String requestId = result.getResponse().getHeader(RequestIdFilter.HEADER_NAME);
        assertThat(requestId).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).isEqualTo(requestId);
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    record ValidationRequest(@NotBlank String name) {
    }

    @RestController
    static class TestController {

        @GetMapping("/api/v1/test/ok")
        Map<String, Object> ok() {
            return Map.of("status", "ok");
        }

        @GetMapping("/api/v1/test/request-id")
        String requestId() {
            return MDC.get(RequestIdFilter.MDC_KEY);
        }

        @PostMapping("/api/v1/test/validate")
        void validate(@Valid @RequestBody ValidationRequest request) {
        }

        @GetMapping("/api/v1/test/conflict")
        void conflict() {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "Resource already exists");
        }

        @GetMapping("/api/v1/test/rate-limited")
        void rateLimited() {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests", true);
        }

        @GetMapping("/api/v1/test/rate-limited-retry-after")
        void rateLimitedWithRetryAfter() {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests", true, 60L);
        }

        @GetMapping("/api/v1/test/boom")
        void boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
