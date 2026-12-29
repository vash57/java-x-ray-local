package com.javaxray;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void traceIsReturnedAsJsonAndSavedInHistory() throws Exception {
        mvc.perform(get("/api/samples")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("variables"));
        mvc.perform(get("/api/info")).andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.startsWith("H2 2.")));
        String body = """
                {"title":"Hello","source":"public class Main { public static void main(String[] a) {\\n int x = 2;\\n System.out.println(x); } }"}
                """;
        mvc.perform(post("/api/trace").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.steps[0].type").value("START"))
                .andExpect(jsonPath("$.steps[1].frames[0].method").value("main"))
                .andExpect(jsonPath("$.classes[0].methods[1].instructions[0].text").value("iconst_2"))
                .andExpect(jsonPath("$.classLoads[0].className").value("Main"));
        mvc.perform(get("/api/history")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Hello"))
                .andExpect(jsonPath("$[0].outputPreview").value("2"));
        String runId = mvc.perform(post("/api/trace").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getHeader("X-Run-Id");
        mvc.perform(put("/api/history/" + runId + "/quiz").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"right\":3,\"asked\":4}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/history"))
                .andExpect(jsonPath("$[0].quizRight").value(3))
                .andExpect(jsonPath("$[0].quizAsked").value(4))
                .andExpect(jsonPath("$[1].quizAsked").doesNotExist());
        mvc.perform(put("/api/history/" + runId + "/quiz").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"right\":5,\"asked\":4}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/history/999999/quiz").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"right\":1,\"asked\":1}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void programsCanBeSavedListedAndDeleted() throws Exception {
        mvc.perform(post("/api/programs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Mine\",\"source\":\"class A {}\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber());
        mvc.perform(get("/api/programs")).andExpect(jsonPath("$[0].title").value("Mine"));
        mvc.perform(delete("/api/programs/1")).andExpect(status().isNoContent());
        mvc.perform(post("/api/programs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Empty\",\"source\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void complexityIsEstimatedFromTheSource() throws Exception {
        String body = "{\"source\":\"public class Main { public static void main(String[] a) { int n = 4; for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) System.out.println(j); } }\"}";
        mvc.perform(post("/api/complexity").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.summary.time.label").value("O(n²)"))
                .andExpect(jsonPath("$.summary.time.nPow").value(2.0))
                .andExpect(jsonPath("$.summary.auxSpace.label").value("O(1)"))
                .andExpect(jsonPath("$.findings[0].kind").value("nested"))
                .andExpect(jsonPath("$.findings[0].dominant").value(true));
        mvc.perform(post("/api/complexity").contentType(MediaType.APPLICATION_JSON).content("{\"source\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void requestsForOtherHostsAreRefused() throws Exception {
        mvc.perform(get("/api/samples").with(r -> {
            r.setServerName("evil.example");
            return r;
        })).andExpect(status().isForbidden());
    }
}
