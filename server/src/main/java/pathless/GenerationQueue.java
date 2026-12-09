package pathless;

import jakarta.annotation.PreDestroy;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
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
    private static final Set<String> TASK_OPERATIONS = Set.of("worksheet", "notes", "scaffold", "supplement");
    private static final Set<String> ACTIVE = Set.of("queued", "running", "succeeded");
    private static final int MAX_ATTEMPTS = 3;
    private static final int WORKER_COUNT = 2;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(GenerationQueue.class);
    private final GenerationStore store;
    private final Records records;
    private final Planner planner;
    private final SourceReader sourceReader;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private final ExecutorService workers = Executors.newFixedThreadPool(WORKER_COUNT,
        Thread.ofPlatform().name("pathless-generation-", 1).factory());
    private final Semaphore availableWorkers = new Semaphore(WORKER_COUNT);

    GenerationQueue(GenerationStore store, Records records, Planner planner, SourceReader sourceReader, ObjectMapper json,
                    PlatformTransactionManager transactionManager) {
        this.store = store;
        this.records = records;
        this.planner = planner;
        this.sourceReader = sourceReader;
        this.json = json;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    List<Map<String, Object>> recent() {
        return store.recent().stream()
            .filter(job -> !PLAN_OPERATIONS.contains(job.operation()) || !planner.confirmedDraft(job.subjectId()))
            .filter(job -> !job.operation().equals("supplement") || planner.appliedSupplement(job.id()) == null)
            .map(job -> view(job, false)).toList();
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
        if (plan && planner.confirmedDraft(subject)) throw conflict("此草稿已确认，请新建计划");
        String version = plan ? planner.planGenerationVersion(input) : planner.taskGenerationVersion(subject);
        if (plan && planner.links(input.get("links")).size() > SourceReader.MAX_LINKS) throw invalid("最多读取 5 条参考链接");
        String fingerprint = digest(requestFingerprint + "\n" + version);
        var existing = store.previous(fingerprint);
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

    @Transactional
    public Map<String, Object> apply(String id) {
        records.lock();
        var job = locked(id);
        if (!job.operation().equals("supplement")) throw conflict("此生成结果无需应用");
        var prior = planner.appliedSupplement(id);
        if (prior != null) return prior;
        if (!job.status().equals("succeeded") || !current(job)) throw conflict("补充建议已失效，请重新生成");
        return planner.applySupplement(id, job.subjectId(), job.result());
    }

    @Scheduled(fixedDelay = 1000)
    void dispatch() {
        store.expire();
        int available = availableWorkers.availablePermits();
        for (int slot = 0; slot < available && availableWorkers.tryAcquire(); slot++) {
            try {
                workers.execute(() -> {
                    try {
                        store.claim(UUID.randomUUID().toString()).ifPresent(this::process);
                    } catch (RuntimeException failure) {
                        LOG.error("Generation worker failed", failure);
                    } finally {
                        availableWorkers.release();
                    }
                });
            } catch (RejectedExecutionException failure) {
                availableWorkers.release();
                if (!workers.isShutdown()) throw failure;
            }
        }
    }

    @PreDestroy
    void stopWorkers() {
        workers.shutdownNow();
    }

    @Scheduled(fixedDelay = 3_600_000)
    void prune() {
        store.prune();
    }

    private void process(GenerationStore.Job job) {
        try {
            if (!current(job)) {
                complete(job, null, "");
                return;
            }
            Map<String, Object> input = job.input();
            var sourceDetails = new LinkedHashMap<String, Object>();
            if (PLAN_OPERATIONS.contains(job.operation())) {
                sourceDetails.putAll(sources(job));
                input = new LinkedHashMap<>(job.input());
                input.put("webSources", sourceDetails.getOrDefault("webSources", List.of()));
            }
            if (!required(job.id()).running(job.lease())) return;
            store.phase(job, "generating");
            var result = new LinkedHashMap<>(planner.generate(job.operation(), job.subjectId(), planner.workspaceGeneration(), input));
            if (job.operation().equals("plan")) result.put("draftId", job.subjectId());
            result.putAll(sourceDetails);
            complete(job, result, "");
        } catch (ResponseStatusException failure) {
            complete(job, null, failure.getReason() == null ? "生成失败" : failure.getReason());
        } catch (RuntimeException failure) {
            LOG.error("Generation {} failed", job.id(), failure);
            complete(job, null, "生成失败，请重试");
        }
    }

    private Map<String, Object> sources(GenerationStore.Job job) {
        var links = planner.links(job.input().get("links"));
        if (links.isEmpty()) return Map.of();
        if (Boolean.TRUE.equals(job.input().get("useManualSource")) && job.input().get("source") instanceof Map<?, ?>) {
            return Map.of();
        }
        String sourceJobId = text(job.input(), "sourceJobId");
        if (job.operation().equals("plan") && !sourceJobId.isEmpty()) {
            var previous = store.find(sourceJobId).filter(candidate -> candidate.operation().equals("routes") &&
                candidate.subjectId().equals(job.subjectId()) && candidate.subjectVersion().equals(job.subjectVersion()) &&
                candidate.status().equals("succeeded") && links.equals(planner.links(candidate.input().get("links"))));
            if (previous.isPresent()) {
                var result = previous.get().result();
                return Map.of("webSources", result.getOrDefault("webSources", List.of()),
                    "sourceWarnings", result.getOrDefault("sourceWarnings", List.of()));
            }
        }
        store.phase(job, "reading_sources");
        var extracted = sourceReader.read(links);
        if (extracted.sources().isEmpty() && !(job.input().get("source") instanceof Map<?, ?>)) {
            throw invalid("无法读取参考链接。请打开原网页，粘贴该网页的摘录后再生成");
        }
        return Map.of("webSources", extracted.sources(), "sourceWarnings", extracted.warnings());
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
        try {
            String current = PLAN_OPERATIONS.contains(job.operation()) ? planner.planGenerationVersion(job.input()) :
                planner.taskGenerationVersion(job.subjectId());
            return job.subjectVersion().equals(current);
        }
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
        catch (JacksonException error) { throw invalid("生成输入无效"); }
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
