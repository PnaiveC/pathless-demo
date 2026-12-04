package pathless;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableScheduling
class GenerationQueue {
    private static final Set<String> PLAN_OPERATIONS = Set.of("routes", "plan");
    private static final Set<String> TASK_OPERATIONS = Set.of("worksheet");
    private static final Set<String> ACTIVE = Set.of("queued", "running", "succeeded");
    private static final int MAX_ATTEMPTS = 3;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(GenerationQueue.class);
    private final GenerationStore store;
    private final Records records;
    private final Planner planner;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;

    GenerationQueue(GenerationStore store, Records records, Planner planner, ObjectMapper json,
                    PlatformTransactionManager transactionManager) {
        this.store = store;
        this.records = records;
        this.planner = planner;
        this.json = json;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    List<Map<String, Object>> recent() {
        return store.recent().stream().map(job -> view(job, false)).toList();
    }

    Map<String, Object> get(String id) {
        return view(required(id), true);
    }

    @Transactional
    public Map<String, Object> enqueue(String key, Map<String, Object> body) {
        if (key.isBlank() || key.length() > 100) throw invalid("请求标识无效");
        String operation = text(body, "operation");
        boolean plan = PLAN_OPERATIONS.contains(operation);
        if (!plan && !TASK_OPERATIONS.contains(operation)) throw invalid("生成类型无效");
        String subject = text(body, "subjectId");
        if (!subject.matches("[A-Za-z0-9_-]{1,100}")) throw invalid("生成对象无效");
        Map<String, Object> input = input(body);
        String payload = canonical(Map.of("operation", operation, "subject", subject, "input", input));
        if (payload.length() > 96000) throw invalid("生成输入过长");
        String requestFingerprint = digest(payload);

        records.lock();
        var previous = store.request(key);
        if (previous.isPresent()) {
            if (!requestFingerprint.equals(previous.get().fingerprint())) throw conflict("请求标识已被使用");
            return view(required(previous.get().jobId()), true);
        }
        String version = plan ? planner.workspaceGeneration() : planner.taskGenerationVersion(subject);
        String fingerprint = digest(requestFingerprint + "\n" + version);
        var existing = store.existing(fingerprint);
        String id = existing.map(GenerationStore.Job::id).orElseGet(() -> UUID.randomUUID().toString());
        if (existing.isEmpty()) store.insert(id, operation, subject, version, fingerprint, input);
        store.remember(key, requestFingerprint, id);
        return view(required(id), true);
    }

    @Transactional
    public Map<String, Object> change(String id, String action) {
        records.lock();
        var job = locked(id);
        switch (action) {
            case "cancel" -> {
                if (Set.of("queued", "running").contains(job.status())) store.finish(id, "cancelled", "", null);
            }
            case "retry" -> {
                if (Set.of("failed", "cancelled").contains(job.status())) {
                    if (!current(job)) throw conflict("生成对象已变更，请重新生成");
                    if (job.attempts() >= MAX_ATTEMPTS) throw conflict("已达到此请求的重试次数上限");
                    var existing = store.existing(job.fingerprint());
                    if (existing.isPresent()) return view(existing.get(), true);
                    store.finish(id, "queued", "", null);
                }
            }
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "生成操作不存在");
        }
        return view(required(id), true);
    }

    @Scheduled(fixedDelay = 1000)
    void processNext() {
        store.expire();
        store.claim(UUID.randomUUID().toString()).ifPresent(this::process);
    }

    private void process(GenerationStore.Job job) {
        try {
            if (!current(job)) {
                complete(job, null, "");
                return;
            }
            var result = planner.generate(job.operation(), job.subjectId(), job.subjectVersion(), job.input());
            complete(job, result, "");
        } catch (ResponseStatusException failure) {
            complete(job, null, failure.getReason() == null ? "生成失败" : failure.getReason());
        } catch (RuntimeException failure) {
            LOG.error("Generation {} failed", job.id(), failure);
            complete(job, null, "生成失败，请重试");
        }
    }

    private void complete(GenerationStore.Job job, Map<String, Object> result, String error) {
        transactions.executeWithoutResult(transaction -> {
            records.lock();
            var latest = locked(job.id());
            if (!latest.running(job.lease())) return;
            if (!current(job) || (result == null && error.isEmpty())) {
                store.finish(job.id(), "stale", "生成对象已变更，请重新生成", null);
                return;
            }
            if (result == null) {
                store.finish(job.id(), "failed", error, null);
                return;
            }
            planner.publishGeneration(job.operation(), job.subjectId(), result);
            store.finish(job.id(), "succeeded", "", result);
        });
    }

    private Map<String, Object> view(GenerationStore.Job job, boolean detail) {
        var view = job.view(detail);
        if (ACTIVE.contains(job.status()) && !current(job)) {
            view.put("status", "stale");
            view.put("phase", "");
            view.put("error", "生成对象已变更，请重新生成");
            view.remove("result");
        }
        if (PLAN_OPERATIONS.contains(job.operation())) view.put("label", text(job.input(), "idea"));
        return view;
    }

    private boolean current(GenerationStore.Job job) {
        if (PLAN_OPERATIONS.contains(job.operation())) return job.subjectVersion().equals(planner.workspaceGeneration());
        try { return job.subjectVersion().equals(planner.taskGenerationVersion(job.subjectId())); }
        catch (ResponseStatusException failure) {
            if (Set.of(HttpStatus.NOT_FOUND, HttpStatus.CONFLICT).contains(failure.getStatusCode())) return false;
            throw failure;
        }
    }

    private GenerationStore.Job required(String id) {
        return store.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "生成记录不存在"));
    }

    private GenerationStore.Job locked(String id) {
        return store.lock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "生成记录不存在"));
    }

    private Map<String, Object> input(Map<String, Object> body) {
        if (!(body.get("input") instanceof Map<?, ?> raw)) throw invalid("缺少生成输入");
        var result = new LinkedHashMap<String, Object>();
        raw.forEach((key, value) -> result.put(key.toString(), value));
        return result;
    }

    private String canonical(Map<String, Object> input) {
        try { return json.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(input); }
        catch (JsonProcessingException error) { throw invalid("生成输入无效"); }
    }

    private String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }

    private String text(Map<String, Object> map, String field) {
        return map.get(field) instanceof String value ? value.strip() : "";
    }

    private ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, reason);
    }

    private ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
