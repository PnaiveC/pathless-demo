package pathless;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WorkbenchTest {
    private MockMvc mvc;
    private Records records;

    @BeforeEach
    void setUp() {
        records = mock(Records.class);
        var planner = new Planner(records, new ObjectMapper(), mock(Model.class));
        mvc = MockMvcBuilders.standaloneSetup(new Workbench(planner, "test-password"),
                new GenerationApi(mock(GenerationQueue.class)))
            .setControllerAdvice(new ApiErrors()).addFilters(new LocalApiFilter())
            .defaultRequest(get("/").header("Host", "127.0.0.1:5173")).build();
    }

    @Test
    void restrictsBrowserRequestsBeforeSessionHandling() throws Exception {
        mvc.perform(get("/api/v1/health").header("Host", "example.invalid")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/health").header("Sec-Fetch-Site", "same-site")).andExpect(status().isForbidden());
        for (String origin : new String[]{"null", "http://127.0.0.1:5174", "https://example.invalid"}) {
            mvc.perform(post("/api/v1/generations/1/apply").header("Origin", origin))
                .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/generations")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("请登录"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void rotatesSessionAndOnlyAllowsSameOriginLogout() throws Exception {
        var session = new MockHttpSession();
        String before = session.getId();
        mvc.perform(post("/api/v1/session").session(session).header("Origin", "http://127.0.0.1:5173")
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"test-password\"}"))
            .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertNotEquals(before, session.getId());
        mvc.perform(delete("/api/v1/session").session(session).header("Sec-Fetch-Site", "cross-site"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/generations").session(session)).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/session").session(session).header("Sec-Fetch-Site", "same-origin"))
            .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
    }

    @Test
    void rejectsMalformedPasswordAndDistinguishesWrongCredentials() throws Exception {
        for (String body : new String[]{"{}", "{\"password\":null}", "{\"password\":42}"}) {
            mvc.perform(post("/api/v1/session").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/session").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"wrong\"}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void distinguishesMissingTaskFromExistingTaskWithEmptyHistory() throws Exception {
        mvc.perform(get("/api/v1/tasks/missing/activities")).andExpect(status().isUnauthorized());
        var session = (MockHttpSession) mvc.perform(post("/api/v1/session")
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"test-password\"}"))
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);

        mvc.perform(get("/api/v1/tasks/missing/activities").session(session))
            .andExpect(status().isNotFound());
        when(records.get("tasks", "existing")).thenReturn("{\"id\":\"existing\"}");
        mvc.perform(get("/api/v1/tasks/existing/activities").session(session))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
    }
}
