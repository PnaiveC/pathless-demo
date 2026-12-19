package pathless;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@RestController
@RequestMapping("/api/v1")
class Workbench {
    private final Planner planner;
    private final String password;

    Workbench(Planner planner, @Value("${pathless.password}") String password) {
        this.planner = planner;
        if (password.isBlank()) throw new IllegalArgumentException("WORKBENCH_PASSWORD 不能为空");
        this.password = password;
    }

    public static void main(String[] args) {
        SpringApplication.run(Workbench.class, args);
    }

    @GetMapping("/health")
    Map<String, String> health() {
        planner.checkDatabase();
        return Map.of("status", "ready");
    }

    @PostMapping(value = "/session", consumes = "application/json")
    void login(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        if (!(body.get("password") instanceof String candidate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供文本密码");
        }
        if (!MessageDigest.isEqual(password.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "密码错误");
        }
        request.getSession(true);
        request.changeSessionId();
        request.getSession().setAttribute("account", true);
    }

    @DeleteMapping("/session")
    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    @GetMapping({"/{kind}", "/{kind}/{id}", "/{kind}/{id}/{action}"})
    Object read(@PathVariable String kind, @PathVariable(required = false) String id,
                @PathVariable(required = false) String action, @RequestParam(required = false) String date,
                HttpServletRequest request) {
        authorize(request);
        return planner.read(kind, id, action, date);
    }

    @RequestMapping(path = {"/{kind}", "/{kind}/{id}", "/{kind}/{id}/{action}"},
                    method = {RequestMethod.POST, RequestMethod.PATCH}, consumes = "application/json")
    Object write(@PathVariable String kind, @PathVariable(required = false) String id,
                 @PathVariable(required = false) String action, @RequestBody Map<String, Object> body,
                 @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) {
        authorize(request);
        return planner.write(key, request.getMethod(), kind, id, action, body);
    }

    static void authorize(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !Boolean.TRUE.equals(session.getAttribute("account"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请登录");
        }
    }
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> explain(ResponseStatusException error) {
        // Framework subclasses may include parser or request details.
        String message = error.getClass() == ResponseStatusException.class && error.getReason() != null
            ? error.getReason() : "请求无法处理";
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", message));
    }
}
