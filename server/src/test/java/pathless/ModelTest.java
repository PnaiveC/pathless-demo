package pathless;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static pathless.ReasoningSettings.Effort.*;

class ModelTest {
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = mock(HttpClient.class);
    private static final String DEEPSEEK = "https://api.deepseek.com";

    @ParameterizedTest
    @CsvSource({
        "routes,true,https://api.deepseek.com,deepseek-flash,enabled,low",
        "plan-first,true,https://api.deepseek.com,deepseek-flash,enabled,low",
        "plan-selected,true,https://api.deepseek.com,deepseek-flash,disabled,",
        "notes,true,https://api.deepseek.com,deepseek-flash,disabled,",
        "scaffold,true,https://api.deepseek.com,deepseek-flash,disabled,",
        "worksheet,true,https://api.deepseek.com,deepseek-flash,,",
        "notes,false,https://api.deepseek.com,deepseek-flash,,",
        "notes,true,https://example.com,deepseek-flash,,",
        "notes,true,https://api.deepseek.com,unknown-model,,"
    })
    void sendsOnlySupportedConfiguredParameters(String scene, boolean enabled, String url, String modelName,
                                                  String thinking, String effort) throws Exception {
        var response = response(200, """
            {"choices":[{"message":{"content":"{\\"answer\\":1}"},"finish_reason":"stop"}]}
            """);
        when(client.send(any(), any())).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            var body = HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
            request.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<>() {
                @Override public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) { body.onSubscribe(subscription); }
                @Override public void onNext(java.nio.ByteBuffer item) { body.onNext(List.of(item)); }
                @Override public void onError(Throwable error) { body.onError(error); }
                @Override public void onComplete() { body.onComplete(); }
            });
            var payload = json.readTree(body.getBody().toCompletableFuture().join());
            assertEquals(modelName, payload.path("model").asText());
            assertEquals("json_object", payload.at("/response_format/type").asText());
            assertEquals("instructions", payload.at("/messages/0/content").asText());
            assertEquals(thinking, payload.at("/thinking/type").asText(null));
            assertEquals(effort, payload.path("reasoning_effort").asText(null));
            assertEquals(thinking == null ? 3 : effort == null ? 4 : 5, payload.size());
            return response;
        });
        assertEquals(1, model(enabled, url, modelName).ask(scene, "instructions", Map.of("title", "fixture")).path("answer").asInt());
    }

    @Test
    void logsBillableTruncationWithoutLoggingResponseContent() throws Exception {
        var result = response(200, """
            {"choices":[{"message":{"content":"","reasoning_content":"PRIVATE_TRACE"},"finish_reason":"length"}],
             "usage":{"prompt_tokens":112,"completion_tokens":512,"completion_tokens_details":{"reasoning_tokens":512}}}
            """);
        when(client.send(any(), any())).thenReturn(result);
        var logger = (Logger) LoggerFactory.getLogger(Model.class);
        var logs = new ListAppender<ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        try {
            var model = model(true, DEEPSEEK, "deepseek-flash");
            var error = assertThrows(ResponseStatusException.class, () -> model.ask("routes", "PRIVATE_PROMPT", Map.of()));
            assertEquals(502, error.getStatusCode().value());
            var logged = logs.list.getFirst().getFormattedMessage();
            assertTrue(logged.contains("scene=routes reasoning=low"));
            assertTrue(logged.contains("input_tokens=112 output_tokens=512 reasoning_tokens=512"));
            assertTrue(logged.contains("finish=length failure=truncated_output"));
            assertFalse(logged.contains("PRIVATE"));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    private Model model(boolean enabled, String url, String name) {
        return new Model(json, url, "test-key", name,
            new ReasoningSettings(enabled, Map.of("routes", LOW, "plan-first", LOW,
                "plan-selected", OFF, "notes", OFF, "scaffold", OFF)), client);
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<Object> response(int code, String body) {
        HttpResponse<Object> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(code);
        when(response.body()).thenReturn(body);
        return response;
    }
}
