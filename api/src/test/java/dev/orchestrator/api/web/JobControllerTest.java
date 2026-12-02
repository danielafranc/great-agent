package dev.orchestrator.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.orchestrator.api.TestcontainersConfiguration;
import dev.orchestrator.core.job.JobSpec;
import dev.orchestrator.core.job.SubmitJobService;
import dev.orchestrator.core.messaging.JobMessages;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** End-to-end checks of POST /jobs against a real PostgreSQL. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JobControllerTest {

    private static final String BODY = """
            {
              "repoUrl": "https://github.com/daniela/turnos-app",
              "baseBranch": "main",
              "title": "Permitir cancelar un turno",
              "description": "Como paciente quiero cancelar un turno hasta 24 h antes.",
              "acceptanceCriteria": "- El turno pasa a CANCELADO"
            }
            """;

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired SubmitJobService submitJobService;
    @Autowired RabbitTemplate rabbit;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        jdbc.update("DELETE FROM jobs");
    }

    private MvcResult postJob(String key, String body) throws Exception {
        var request = post("/jobs").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request).andReturn();
    }

    private int jobCount() {
        return jdbc.queryForObject("SELECT count(*) FROM jobs", Integer.class);
    }

    @Test
    void newJobIsAccepted() throws Exception {
        mvc.perform(post("/jobs").header("Idempotency-Key", "story-42")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.jobId").isString())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/jobs/")));
        assertEquals(1, jobCount());
    }

    @Test
    void replayReturnsSameJobWith200() throws Exception {
        MvcResult first = postJob("story-42", BODY);
        MvcResult replay = postJob("story-42", BODY);

        assertEquals(202, first.getResponse().getStatus());
        assertEquals(200, replay.getResponse().getStatus());
        assertEquals(first.getResponse().getContentAsString(), replay.getResponse().getContentAsString());
        assertEquals(1, jobCount());
    }

    @Test
    void reusedKeyWithDifferentBodyIs422() throws Exception {
        postJob("story-42", BODY);
        MvcResult other = postJob("story-42", BODY.replace("\"main\"", "\"develop\""));

        assertEquals(422, other.getResponse().getStatus());
        assertEquals(1, jobCount());
    }

    @Test
    void missingKeyIs400() throws Exception {
        assertEquals(400, postJob(null, BODY).getResponse().getStatus());
        assertEquals(0, jobCount());
    }

    @Test
    void missingRequiredFieldIs400() throws Exception {
        assertEquals(400, postJob("story-1", "{\"repoUrl\": \"https://github.com/daniela/turnos-app\"}")
                .getResponse().getStatus());
    }

    /** The race your service must survive: many requests with the same key at the same instant. */
    @Test
    void concurrentSubmissionsWithSameKeyCreateExactlyOneJob() throws Exception {
        JobSpec spec = new JobSpec("https://github.com/daniela/turnos-app", "main", "Concurrencia",
                "Diez clientes reintentan a la vez", "");
        int threads = 10;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<String>> calls = IntStream.range(0, threads)
                    .<Callable<String>>mapToObj(i -> () -> submitJobService.submit("story-race", spec).job().id().toString())
                    .toList();
            List<String> ids = pool.invokeAll(calls).stream().map(JobControllerTest::get).distinct().toList();

            assertEquals(1, ids.size(), "every caller must get the same job id");
        }
        assertEquals(1, jobCount());
    }

    private static String get(Future<String> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new AssertionError("a concurrent submit failed", e);
        }
    }

    /**
     * F04 end to end: the HTTP call only writes to PostgreSQL, and the scheduled relay is what moves
     * the message to RabbitMQ. Other tests share this queue, so this one looks for its own job id.
     */
    @Test
    void acceptedJobReachesTheQueueThroughTheRelay() throws Exception {
        MvcResult result = postJob("story-e2e", BODY);
        String jobId = JsonPath.read(result.getResponse().getContentAsString(), "$.jobId");

        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        boolean found = false;
        while (!found && System.nanoTime() < deadline) {
            Message message = rabbit.receive(JobMessages.QUEUED_QUEUE, 500);
            found = message != null
                    && new String(message.getBody(), StandardCharsets.UTF_8).contains(jobId);
        }

        assertTrue(found, "JobQueued message for " + jobId + " should reach " + JobMessages.QUEUED_QUEUE);
    }
}
