package com.openkindlerss.operations;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.support.PostgresIntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 自定义 OpenAPI/Swagger UI 路径在显式启用后同样允许匿名只读查看，业务端点仍受保护。
 */
@SpringBootTest(properties = {
    "openapi.enabled=true",
    "openapi.api-docs-path=/api/v1/docs/openapi.json",
    "openapi.swagger-ui-path=/api/v1/docs/ui.html"
})
@AutoConfigureMockMvc
class OpenApiCustomPathIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void customDocumentationPathsArePubliclyReadableWhileBusinessEndpointsStayProtected() throws Exception {
        mockMvc.perform(get("/api/v1/docs/openapi.json"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/docs/openapi.json/swagger-config"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").value("/api/v1/docs/openapi.json"));

        mockMvc.perform(get("/api/v1/docs/ui.html"))
            .andExpect(status().isFound())
            .andExpect(header().string(
                "Location",
                org.hamcrest.Matchers.containsString("/api/v1/docs/swagger-ui/index.html")));

        mockMvc.perform(get("/api/v1/docs/swagger-ui/index.html"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/docs/swagger-ui/swagger-initializer.js"))
            .andExpect(status().isOk())
            .andExpect(result -> org.assertj.core.api.Assertions.assertThat(
                    result.getResponse().getContentAsString())
                .contains("\"/api/v1/docs/openapi.json/swagger-config\""));

        // 自定义文档路径不会改变默认业务 API 的会话保护。
        mockMvc.perform(get("/api/v1/auth/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));

        // 默认文档路径不再挂载。
        mockMvc.perform(get("/api/v1/openapi"))
            .andExpect(status().isNotFound());
    }
}
