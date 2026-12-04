package pathless;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class PreparedResourcesTest {
    private final ObjectMapper json = new ObjectMapper();
    private final PreparedResources resources = new PreparedResources(json, mock(Model.class));

    @Test
    void retainsProjectTreeAndFileContents() {
        var entries = List.of(file("README.md", "# Vue ref() practice\n"), file("package.json", "{\"type\":\"module\"}"),
            file("src/main.js", "import { ref } from 'vue'\nconst count = ref(0)\n"));
        var generated = resources.resources("scaffold", "练习 Vue ref()", json.valueToTree(entries));
        assertEquals("scaffold", generated.get("kind"));
        assertEquals(entries, generated.get("files"));
    }

    @Test
    void rejectsEscapesAndFileDirectoryCollisions() {
        for (String path : List.of("../file.txt", "C:/file.txt", "/file.txt", "src\\file.txt", "src/CON.txt", "x/.. /y")) {
            assertThrows(ResponseStatusException.class, () -> resources.resources("scaffold", "练习",
                json.valueToTree(List.of(file("README.md", "read me"), file(path, "no")))), path);
        }
        assertThrows(ResponseStatusException.class, () -> resources.resources("scaffold", "练习",
            json.valueToTree(List.of(file("README.md", "read me"), file("src", "file"), file("SRC/app.js", "file")))));
    }

    private Map<String, String> file(String path, String content) {
        return Map.of("path", path, "content", content, "description", "用途");
    }
}
