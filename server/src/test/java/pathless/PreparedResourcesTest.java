package pathless;

import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PreparedResourcesTest {
    private final ObjectMapper json = new ObjectMapper();
    private final PreparedResources resources = new PreparedResources(json, mock(Model.class));

    @Test
    void rollbackRestoresLongerPromptsWithSameFileContract() {
        var model = mock(Model.class);
        var resources = new PreparedResources(json, model);
        var context = Map.<String, Object>of("title", "练习");
        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        for (var args : Map.of("notes", List.of(file("学习资料.md", "# 资料")),
                              "scaffold", List.of(file("README.md", "# 项目"), file("main.js", "console.log(1)"))).entrySet()) {
            String operation = args.getKey();
            when(model.ask(eq(operation), anyString(), eq(context))).thenReturn(
                json.valueToTree(Map.of("summary", "练习", "files", args.getValue())));
            when(model.routingEnabled()).thenReturn(true, false);
            assertEquals(args.getValue(), resources.generate(operation, context).get("files"));
            assertEquals(args.getValue(), resources.generate(operation, context).get("files"));
        }
        verify(model, times(4)).ask(anyString(), captor.capture(), eq(context));
        var prompts = captor.getAllValues();
        for (int index : List.of(0, 2)) assertTrue(prompts.get(index).length() < prompts.get(index + 1).length());
        assertTrue(prompts.stream().anyMatch(prompt -> prompt.startsWith("为当前任务准备一份")));
        assertTrue(prompts.stream().anyMatch(prompt -> prompt.startsWith("为当前任务准备一个")));
    }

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
