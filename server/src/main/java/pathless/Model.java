package pathless;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class Model {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Model.class);
    private final ObjectMapper json;
    private final String url, key, name;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    Model(ObjectMapper json, @Value("${pathless.model-url}") String url,
          @Value("${pathless.model-key}") String key, @Value("${pathless.model-name}") String name) {
        this.json = json;
        this.url = completionsUrl(url);
        this.key = key;
        this.name = name;
    }

    private static String completionsUrl(String configured) {
        if (configured.isBlank()) return configured;
        var uri = URI.create(configured.strip());
        String path = uri.getPath();
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) return configured;
        if (path == null || path.isEmpty() || path.equals("/")) return configured.replaceAll("/+$", "") + "/v1/chat/completions";
        if (path.equals("/v1") || path.equals("/v1/")) return configured.replaceAll("/+$", "") + "/chat/completions";
        return configured;
    }

    JsonNode ask(String instructions, Object input) {
        if (url.isBlank() || key.isBlank() || name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "模型尚未配置，可继续手动安排");
        }
        long started = System.nanoTime();
        try {
            var payload = Map.of("model", name, "response_format", Map.of("type", "json_object"),
                "messages", List.of(Map.of("role", "system", "content", instructions),
                    Map.of("role", "user", "content", json.writeValueAsString(input))));
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.info("model_call status={} duration_ms={}", response.statusCode(), elapsedMillis(started));
                throw new IllegalStateException("Model request failed");
            }
            var body = json.readTree(response.body());
            var usage = body.path("usage");
            log.info("model_call status=200 duration_ms={} input_tokens={} output_tokens={}", elapsedMillis(started),
                usageToken(usage.path("prompt_tokens")), usageToken(usage.path("completion_tokens")));
            return json.readTree(body.at("/choices/0/message/content").asText());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (Exception e) {
            throw unavailable();
        }
    }

    private long elapsedMillis(long started) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private String usageToken(JsonNode token) {
        return token.isIntegralNumber() ? token.asText() : "unknown";
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型请求失败，可重试或继续手动安排");
    }
}
