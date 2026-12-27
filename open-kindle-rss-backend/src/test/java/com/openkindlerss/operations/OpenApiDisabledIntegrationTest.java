package com.openkindlerss.operations;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.openkindlerss.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 默认关闭 OpenAPI 时，Swagger/OpenAPI 及默认 webjars 路径均不挂载。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiDisabledIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void openApiAndSwaggerEndpointsAreNotMountedByDefault() throws Exception {
        for (String path : new String[] {
            "/api/v1/openapi",
            "/api/v1/openapi/swagger-config",
            "/api/v1/swagger-ui.html",
            "/api/v1/swagger-ui/index.html",
            "/v3/api-docs",
            "/swagger-ui/index.html",
            "/webjars/swagger-ui/index.html"
        }) {
            mockMvc.perform(get(path))
                .andExpect(status().isNotFound());
        }
    }
}
