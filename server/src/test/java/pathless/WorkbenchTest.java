package pathless;

import com.fasterxml.jackson.databind.ObjectMapper;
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
        mvc = MockMvcBuilders.standaloneSetup(new Workbench(planner, "test-password")).build();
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
