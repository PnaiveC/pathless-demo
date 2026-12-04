package pathless;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/generations")
class GenerationApi {
    private final GenerationQueue queue;

    GenerationApi(GenerationQueue queue) {
        this.queue = queue;
    }

    @GetMapping
    List<Map<String, Object>> recent(HttpServletRequest request) {
        Workbench.authorize(request);
        return queue.recent();
    }

    @GetMapping("/{id}")
    Map<String, Object> read(@PathVariable String id, HttpServletRequest request) {
        Workbench.authorize(request);
        return queue.get(id);
    }

    @PostMapping(consumes = "application/json")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, Object> enqueue(@RequestHeader("Idempotency-Key") String key,
                                @RequestBody Map<String, Object> body, HttpServletRequest request) {
        Workbench.authorize(request);
        return queue.enqueue(key, body);
    }

    @PostMapping("/{id}/{action}")
    Map<String, Object> change(@PathVariable String id, @PathVariable String action, HttpServletRequest request) {
        Workbench.authorize(request);
        return queue.change(id, action);
    }

    @PostMapping("/{id}/apply")
    Map<String, Object> apply(@PathVariable String id, HttpServletRequest request) {
        Workbench.authorize(request);
        return queue.apply(id);
    }
}
