package pathless;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@EnableConfigurationProperties(ReasoningSettings.class)
class Model {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Model.class);
    private final ObjectMapper json;
    private final String url, key, name;
    private final ReasoningSettings reasoning;
    private final boolean supportsReasoning;
    private final HttpClient client;

    @Autowired
    Model(ObjectMapper json, @Value("${pathless.model-url}") String url,
          @Value("${pathless.model-key}") String key, @Value("${pathless.model-name}") String name,
          ReasoningSettings reasoning) {
        this(json, url, key, name, reasoning, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    Model(ObjectMapper json, String url, String key, String name, ReasoningSettings reasoning, HttpClient client) {
        this.json = json;
        this.client = client;
        this.url = completionsUrl(url);
        this.key = key;
        this.name = name;
        this.reasoning = reasoning;
        var endpoint = URI.create(this.url);
        this.supportsReasoning = "https".equalsIgnoreCase(endpoint.getScheme())
            && "api.deepseek.com".equalsIgnoreCase(endpoint.getHost())
            && Set.of("deepseek-flash", "deepseek-v4-flash", "deepseek-v4-flash-vision-exp", "deepseek-v4-pro").contains(name);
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

    boolean routingEnabled() {
        return reasoning.enabled();
    }

    JsonNode ask(String scene, String instructions, Object input) {
        long started = System.nanoTime();
        var effort = routingEnabled() && supportsReasoning ? reasoning.forScene(scene) : ReasoningSettings.Effort.DEFAULT;
        String policy = "scene_config";
        if (!routingEnabled()) policy = "rollback";
        else if (!supportsReasoning) policy = "unsupported_model";
        else if (effort == ReasoningSettings.Effort.DEFAULT) policy = "model_default";
        String failure = "request_error";
        String finish = "unknown";
        int status = 0;
        JsonNode usage = null;
        JsonNode message = null;
        try {
            if (url.isBlank() || key.isBlank() || name.isBlank()) {
                failure = "not_configured";
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "模型尚未配置，可继续手动安排");
            }
            var payload = new LinkedHashMap<String, Object>(Map.of("model", name, "response_format", Map.of("type", "json_object"),
                "messages", List.of(Map.of("role", "system", "content", instructions),
                    Map.of("role", "user", "content", json.writeValueAsString(input)))));
            if (effort != ReasoningSettings.Effort.DEFAULT) {
                boolean enabled = effort != ReasoningSettings.Effort.OFF;
                payload.put("thinking", Map.of("type", enabled ? "enabled" : "disabled"));
                if (enabled) payload.put("reasoning_effort", effort.name().toLowerCase(Locale.ROOT));
            }
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            status = response.statusCode();
            failure = status == 200 ? "invalid_response" : "http_error";
            var body = json.readTree(response.body());
            usage = body.path("usage");
            if (status != 200) throw unavailable();
            if (body.hasNonNull("error")) {
                failure = "provider_error";
                throw unavailable();
            }
            var choice = body.at("/choices/0");
            finish = switch (choice.path("finish_reason").asText()) {
                case "stop", "length", "content_filter", "tool_calls", "insufficient_system_resource", "aborted" ->
                    choice.path("finish_reason").asText();
                default -> "unknown";
            };
            message = choice.path("message");
            String content = message.path("content").asText();
            failure = finish.equals("length") ? "truncated_output" : content.isBlank() ? "empty_output" : "invalid_json";
            var result = json.readTree(content);
            if (result == null || !result.isObject()) throw unavailable();
            failure = "none";
            return result;
        } catch (InterruptedException e) {
            failure = "interrupted";
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (HttpTimeoutException e) {
            failure = "timeout";
            throw unavailable();
        } catch (java.io.IOException e) {
            if (status == 0) failure = "transport_error";
            throw unavailable();
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw unavailable();
        } finally {
            String reasoningTokens = usageToken(usage, "/completion_tokens_details/reasoning_tokens");
            String observed = message != null && !message.path("reasoning_content").asText("").isBlank() ? "enabled"
                : reasoningTokens.equals("0") ? "none" : reasoningTokens.equals("unknown") ? "unknown" : "enabled";
            log.info("model_call model={} scene={} reasoning={} policy={} observed_reasoning={} status={} duration_ms={} "
                    + "input_tokens={} output_tokens={} reasoning_tokens={} cache_hit_tokens={} cache_miss_tokens={} finish={} failure={}",
                name, scene, effort.name().toLowerCase(Locale.ROOT), policy, observed, status, elapsedMillis(started),
                usageToken(usage, "/prompt_tokens"), usageToken(usage, "/completion_tokens"), reasoningTokens,
                usageToken(usage, "/prompt_cache_hit_tokens"), usageToken(usage, "/prompt_cache_miss_tokens"), finish, failure);
        }
    }

    private long elapsedMillis(long started) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private String usageToken(JsonNode usage, String field) {
        if (usage == null) return "unknown";
        var token = usage.at(field);
        return token.isIntegralNumber() ? token.asText() : "unknown";
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型请求失败，可重试或继续手动安排");
    }
}
