package pathless;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pathless.reasoning")
record ReasoningSettings(boolean enabled, Map<String, Effort> scenes) {
    enum Effort { DEFAULT, OFF, LOW, HIGH, MAX }

    Effort forScene(String scene) {
        return scenes.getOrDefault(scene, Effort.DEFAULT);
    }
}
