package pathless;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Planner {
    private final Records records;
    private final ObjectMapper json;
    private final Model model;

    Planner(Records records, ObjectMapper json, Model model) {
        this.records = records;
        this.json = json;
        this.model = model;
    }

    void checkDatabase() {
        records.get("system", "write-lock");
    }

    Object read(String kind, String id, String action, String requestedDate) {
        if (id == null && kind.equals("goals")) return all("goals");
        if (id == null && kind.equals("tasks")) {
            var day = requestedDate == null ? today() : date(requestedDate);
            return all("tasks").stream().filter(task ->
                !Boolean.TRUE.equals(task.get("withdrawn")) &&
                (task.get("goalId") == null || !Boolean.TRUE.equals(get("goals", string(task, "goalId")).get("archived"))) &&
                (task.get("date") == null || string(task, "date").equals(day.toString()) ||
                    (!Boolean.TRUE.equals(task.get("done")) && date(string(task, "date")).isBefore(day))))
                .sorted(Comparator.comparing(task -> string(task, "date"))).toList();
        }
        if (action == null && Set.of("goals", "tasks").contains(kind)) return get(kind, id);
        if ("schedule".equals(action) && kind.equals("goals")) {
            get("goals", id);
            var day = requestedDate == null ? today() : date(requestedDate);
            return pending(id).stream().filter(task -> date(string(task, "date")).isAfter(day))
                .sorted(Comparator.comparing(task -> string(task, "date"))).toList();
        }
        if ("activities".equals(action) && kind.equals("tasks")) return activities(id);
        if ("pack".equals(action) && kind.equals("tasks")) {
            return get("pack", packId(get("tasks", id)));
        }
        throw error(HttpStatus.NOT_FOUND, "入口不存在");
    }

    @Transactional
    public Object write(String key, String method, String kind, String id, String action, Map<String, Object> input) {
        if (key.isBlank() || key.length() > 100) throw invalid("请求标识无效");
        records.lock();
        String route = method + "/" + kind + "/" + id + "/" + action;
        var previous = find("request", key);
        if (previous != null) {
            if (!route.equals(previous.get("route")) || !input.equals(previous.get("input"))) {
                throw error(HttpStatus.CONFLICT, "请求标识已被使用");
            }
            return previous.get("result");
        }
        Object result;
        if (kind.equals("goals") && action == null && (id == null ? method.equals("POST") : method.equals("PATCH"))) result = goal(id, input);
        else if (kind.equals("tasks") && action == null && (id == null ? method.equals("POST") : method.equals("PATCH"))) result = singleTask(id, input);
        else if (method.equals("POST") && kind.equals("tasks") && "activities".equals(action)) result = activity(id, input);
        else if (method.equals("POST") && kind.equals("goals") && "drafts".equals(action)) result = draft(id, input);
        else if (method.equals("POST") && kind.equals("goals") && "changes".equals(action)) result = change(id, input);
        else if (method.equals("POST") && kind.equals("goals") && "reviews".equals(action)) result = review(id, input);
        else if (method.equals("POST") && kind.equals("packs") && "prepare".equals(id) && action == null) result = prepare(input);
        else throw error(HttpStatus.NOT_FOUND, "入口不存在");
        put("request", key, Map.of("route", route, "input", input, "result", result));
        return result;
    }

    private Map<String, Object> goal(String id, Map<String, Object> input) {
        var goal = id == null ? new LinkedHashMap<String, Object>() : get("goals", id);
        if (id != null) revision(goal, input);
        return saveGoal(goal, input, false);
    }

    private Map<String, Object> saveGoal(Map<String, Object> goal, Map<String, Object> input, boolean ignoreCapacity) {
        var before = new LinkedHashMap<>(goal);
        goal.putIfAbsent("id", uuid());
        for (String field : List.of("title", "outcome", "foundation", "start", "deadline", "zone", "minutes", "exceptions", "archived", "unplannedMinutes")) {
            if (input.containsKey(field)) goal.put(field, input.get(field));
        }
        required(goal, "title");
        goal.putIfAbsent("start", today().toString());
        goal.putIfAbsent("zone", "Asia/Shanghai");
        try { ZoneId.of(required(goal, "zone")); }
        catch (java.time.DateTimeException e) { throw invalid("时区无效"); }
        var start = date(required(goal, "start"));
        var deadline = date(required(goal, "deadline"));
        if (deadline.isBefore(start) || deadline.isAfter(start.plusYears(1))) throw invalid("目标日期范围无效");
        number(goal, "minutes", 0, 1440);
        if (goal.containsKey("exceptions")) {
            if (!(goal.get("exceptions") instanceof Map<?, ?> dates)) throw invalid("预算例外无效");
            dates.forEach((day, minutes) -> {
                var parsed = date(day.toString());
                if (parsed.isBefore(start) || parsed.isAfter(deadline)) throw invalid("预算例外超出目标日期");
                if (!(minutes instanceof Integer value) || value < 0 || value > 1440) throw invalid("预算例外分钟无效");
            });
        }
        goal.putIfAbsent("unplannedMinutes", 0);
        number(goal, "unplannedMinutes", 0, 525600);
        if (!ignoreCapacity && !Boolean.TRUE.equals(goal.get("archived"))) {
            var tasks = pending(string(goal, "id"));
            tasks.forEach(task -> withinGoal(goal, date(required(task, "date"))));
            checkCapacity(goal, tasks);
        }
        bump(goal);
        history(goal, before, "目标更新", List.of());
        return goal;
    }

    private Map<String, Object> singleTask(String id, Map<String, Object> input) {
        var old = id == null ? new LinkedHashMap<String, Object>() : get("tasks", id);
        var task = task(old, input);
        if (task.get("goalId") != null) {
            var goal = get("goals", string(task, "goalId"));
            revision(goal, input);
            validateTask(goal, task);
            var proposed = new ArrayList<>(pending(string(goal, "id")));
            proposed.removeIf(item -> item.get("id").equals(task.get("id")));
            if (pending(task)) proposed.add(task);
            if (input.keySet().stream().anyMatch(field -> !Set.of("startFeedback", "baseRevision").contains(field))) checkCapacity(goal, proposed);
            bump(goal);
            history(goal, goal, "手动安排", List.of(Map.of("before", old, "after", task)));
        }
        put("tasks", string(task, "id"), task);
        return task;
    }

    private Map<String, Object> task(Map<String, Object> old, Map<String, Object> input) {
        var task = new LinkedHashMap<>(old);
        task.putIfAbsent("id", uuid());
        if (old.isEmpty() && input.get("goalId") != null) task.put("goalId", required(input, "goalId"));
        for (String field : List.of("title", "date", "minutes", "standard", "kind", "difficulty", "reason", "needsTemplate", "withdrawn", "startFeedback")) {
            if (input.containsKey(field)) task.put(field, input.get(field));
        }
        required(task, "title");
        if (task.get("date") != null) date(required(task, "date"));
        if (task.get("minutes") != null) number(task, "minutes", 1, 1440);
        task.putIfAbsent("originalDate", task.get("date"));
        task.putIfAbsent("originalMinutes", task.get("minutes"));
        if (!task.containsKey("remaining") || (activities(string(task, "id")).isEmpty() && input.containsKey("minutes"))) {
            task.put("remaining", task.get("minutes"));
        }
        var contentFields = List.of("title", "standard", "kind", "needsTemplate");
        boolean changed = contentFields.stream().anyMatch(field -> !Objects.equals(old.get(field), task.get(field)));
        if (!old.isEmpty() && !Objects.equals(old.get("standard"), task.get("standard"))
            && !activities(string(task, "id")).isEmpty()) throw invalid("已有行动，请另建任务承接新标准");
        if (old.containsKey("startFeedback") && !Objects.equals(old.get("startFeedback"), task.get("startFeedback"))) {
            throw invalid("已记录首次启动反馈");
        }
        task.put("contentRevision", count(old, "contentRevision") + (changed ? 1 : 0));
        return task;
    }

    private void validateTask(Map<String, Object> goal, Map<String, Object> task) {
        if (Boolean.TRUE.equals(goal.get("archived"))) throw invalid("目标已归档");
        if (!pending(task)) return;
        withinGoal(goal, date(required(task, "date")));
        number(task, "minutes", 1, 1440);
        required(task, "standard");
    }

    private Map<String, Object> activity(String id, Map<String, Object> input) {
        var task = get("tasks", id);
        if (Boolean.TRUE.equals(task.get("withdrawn"))) throw invalid("任务已撤下");
        var day = date(required(input, "date"));
        var goal = task.get("goalId") == null ? null : get("goals", string(task, "goalId"));
        if (goal != null && Boolean.TRUE.equals(goal.get("archived"))) throw invalid("目标已归档");
        var zone = goal == null ? ZoneId.of("Asia/Shanghai") : ZoneId.of(string(goal, "zone"));
        if (day.isAfter(LocalDate.now(zone))) throw invalid("执行日不能在未来");
        String outcome = required(input, "outcome");
        int minutes = number(input, "minutes", outcome.equals("notDone") ? 0 : 1, outcome.equals("notDone") ? 0 : 1440);
        var history = activities(id);
        var latest = history.stream().filter(a -> !"practice".equals(a.get("outcome"))).reduce((a, b) -> b).orElse(null);
        if (outcome.equals("practice") && !Boolean.TRUE.equals(task.get("done"))) throw invalid("完成后才能记录复习");
        if (!outcome.equals("practice") && Boolean.TRUE.equals(task.get("done"))
            && (latest == null || !day.isBefore(date(string(latest, "date"))))) throw invalid("已完成，可记录复习或补记更早的行动");
        int remaining = switch (outcome) {
            case "done", "practice" -> 0;
            case "notDone" -> count(task, "remaining");
            case "partial", "blocked" -> {
                required(input, "notes");
                yield number(input, "remaining", 1, 1440);
            }
            default -> throw invalid("选择有效的行动结果");
        };
        var action = new LinkedHashMap<String, Object>();
        action.put("id", uuid());
        action.put("taskId", id);
        action.put("sequence", history.size() + 1);
        action.put("date", day.toString());
        action.put("outcome", outcome);
        action.put("minutes", minutes);
        action.put("remaining", remaining);
        action.put("notes", string(input, "notes"));
        action.put("feeling", string(input, "feeling"));
        action.put("standard", string(task, "standard"));
        action.put("estimate", task.get("minutes"));
        put("activities", string(action, "id"), action);
        if (!outcome.equals("practice") && (latest == null || !day.isBefore(date(string(latest, "date"))))) {
            task.put("remaining", remaining);
            task.put("done", outcome.equals("done"));
            task.put("outcome", outcome);
            if (outcome.equals("done")) task.put("completedOn", day.toString());
            put("tasks", id, task);
        }
        if (goal != null && !outcome.equals("practice")) bump(goal);
        return action;
    }

    private Map<String, Object> draft(String id, Map<String, Object> input) {
        var goal = get("goals", id);
        if (Boolean.TRUE.equals(goal.get("archived"))) throw invalid("目标已归档");
        required(goal, "outcome");
        required(goal, "foundation");
        var start = date(required(input, "date"));
        withinGoal(goal, start);
        var end = Collections.min(List.of(start.plusDays(6), date(string(goal, "deadline"))));
        var response = model.ask("""
            给开发学习目标制定中文近期草案。输出 JSON 对象，字段 tasks 为数组，
            每项有 title, date (ISO 日期), minutes (正整数), standard, kind (reading 或 coding), difficulty, reason。
            日期限于 windowStart 到 windowEnd，每日不超过预算。只安排新的任务。
            """, Map.of("goal", goal, "existing", pending(id), "windowStart", start.toString(), "windowEnd", end.toString()));
        if (response == null || !response.path("tasks").isArray() || response.path("tasks").isEmpty() || response.path("tasks").size() > 50) {
            throw error(HttpStatus.BAD_GATEWAY, "模型没有提供可编辑任务");
        }
        var proposals = json.convertValue(response.path("tasks"), new TypeReference<List<Map<String, Object>>>() {});
        for (var proposal : proposals) {
            required(proposal, "title");
            required(proposal, "standard");
            number(proposal, "minutes", 1, 1440);
            var day = date(required(proposal, "date"));
            if (day.isBefore(start) || day.isAfter(end)) throw invalid("模型任务超出排程窗口，请重试");
        }
        var combined = new ArrayList<>(pending(id));
        combined.addAll(proposals);
        return Map.of("baseRevision", count(goal, "revision"), "tasks", proposals,
            "overloads", overloads(goal, combined));
    }

    private Map<String, Object> change(String id, Map<String, Object> input) {
        var goal = get("goals", id);
        revision(goal, input);
        var before = new LinkedHashMap<>(goal);
        if (input.containsKey("deadline")) {
            var end = date(required(input, "deadline"));
            var start = date(string(goal, "start"));
            if (end.isBefore(start) || end.isAfter(start.plusYears(1))) throw invalid("目标期限无效");
            goal.put("deadline", end.toString());
        }
        if (!(input.get("tasks") instanceof List<?> list)) throw invalid("任务清单无效");
        var planned = new ArrayList<>(pending(id));
        var updates = new ArrayList<Map<String, Object>>();
        var changes = new ArrayList<Map<String, Object>>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?>)) throw invalid("任务内容无效");
            Map<String, Object> edit = json.convertValue(item, new TypeReference<>() {});
            var old = edit.containsKey("id") ? get("tasks", required(edit, "id")) : Map.<String, Object>of();
            if (!old.isEmpty() && !id.equals(old.get("goalId"))) throw invalid("任务不属于目标");
            edit.put("goalId", id);
            var task = task(old, edit);
            validateTask(goal, task);
            planned.removeIf(existing -> existing.get("id").equals(task.get("id")));
            if (pending(task)) planned.add(task);
            updates.add(task);
            changes.add(Map.of("before", old, "after", task));
        }
        planned.forEach(task -> validateTask(goal, task));
        checkCapacity(goal, planned);
        updates.forEach(task -> put("tasks", string(task, "id"), task));
        bump(goal);
        history(goal, before, string(input, "reason"), changes);
        return goal;
    }

    private Map<String, Object> review(String id, Map<String, Object> input) {
        var goal = get("goals", id);
        var day = date(required(input, "date"));
        if (day.isBefore(date(string(goal, "start")))) throw invalid("日结不能早于目标开始日");
        var tasks = pending(id);
        var backlog = tasks.stream().filter(task -> !date(string(task, "date")).isAfter(day)).toList();
        int remaining = count(goal, "unplannedMinutes") + tasks.stream().mapToInt(task -> count(task, "remaining")).sum();
        int budget = !day.isBefore(date(string(goal, "deadline"))) ? 0 : day.plusDays(1).datesUntil(date(string(goal, "deadline")).plusDays(1)).mapToInt(date -> budget(goal, date)).sum();
        var future = tasks.stream().filter(task -> date(string(task, "date")).isAfter(day)).toList();
        var loads = overloads(goal, future);
        var blocked = tasks.stream().anyMatch(task -> "blocked".equals(task.get("outcome")));
        var result = new LinkedHashMap<String, Object>();
        result.put("backlog", backlog);
        result.put("remaining", remaining);
        result.put("budget", budget);
        result.put("deficit", Math.max(0, remaining - budget));
        result.put("overloads", loads);
        result.put("blocked", blocked);
        boolean eligible = remaining > budget || !loads.isEmpty() || blocked;
        if ((eligible || Boolean.TRUE.equals(input.get("manual"))) && Boolean.TRUE.equals(input.get("suggest"))) {
            String cacheKey = id + ":" + day + ":" + count(goal, "revision");
            var cached = find("review", cacheKey);
            if (cached != null) return cached;
            var suggestion = model.ask("""
                输出中文 JSON 对象，包含 advice 字符串。解释延期缺口、受阻项和可选安排。
                不得声称已更改目标，给出建议日期或可缩减的交付项。
                """, Map.of("goal", goal, "pending", tasks, "comparison", result));
            if (suggestion == null || suggestion.path("advice").asText().isBlank()) {
                throw error(HttpStatus.BAD_GATEWAY, "模型没有返回调整建议");
            }
            result.put("advice", suggestion.path("advice").asText());
            put("review", cacheKey, result);
        }
        return result;
    }

    private List<Map<String, Object>> prepare(Map<String, Object> input) {
        List<Map<String, Object>> tasks;
        if (input.containsKey("taskId")) tasks = List.of(get("tasks", required(input, "taskId")));
        else {
            String goalId = required(input, "goalId");
            if (Boolean.TRUE.equals(get("goals", goalId).get("archived"))) throw invalid("目标已归档");
            var day = date(required(input, "date"));
            tasks = pending(goalId).stream().filter(task -> day.toString().equals(task.get("date"))).toList();
        }
        var packs = new ArrayList<Map<String, Object>>();
        for (var task : tasks) {
            if (Boolean.TRUE.equals(task.get("withdrawn")) || (task.get("goalId") != null &&
                Boolean.TRUE.equals(get("goals", string(task, "goalId")).get("archived")))) throw invalid("任务已撤下或归档");
            String id = packId(task);
            var pack = find("pack", id);
            if (pack == null) {
                pack = new LinkedHashMap<>();
                pack.put("taskId", task.get("id"));
                pack.put("status", "ready");
                pack.put("firstStep", "打开任务参考，开始：" + string(task, "title"));
                pack.put("exercise", "按任务要求完成练习，记录实际产出或阻碍。");
                pack.put("standard", string(task, "standard"));
                var title = string(task, "title") + " " + string(task, "standard") +
                    (task.get("goalId") == null ? "" : string(get("goals", string(task, "goalId")), "title"));
                if (title.toLowerCase(Locale.ROOT).matches(".*(\\bgo\\b|golang).*")) {
                    pack.put("reference", "https://go.dev/doc/tutorial/getting-started");
                }
                if ("coding".equals(task.get("kind")) && Boolean.TRUE.equals(task.get("needsTemplate"))) {
                    pack.put("templatePath", "exercise-" + task.get("id") + ".md");
                    pack.put("template", "# " + string(task, "title") + "\n\n## 完成标准\n" + string(task, "standard") + "\n\n## 结果\n");
                }
                put("pack", id, pack);
            }
            packs.add(pack);
        }
        return packs;
    }

    private List<Map<String, Object>> overloads(Map<String, Object> goal, List<Map<String, Object>> tasks) {
        var use = new TreeMap<LocalDate, Integer>();
        for (var task : tasks) {
            use.merge(date(required(task, "date")), task.containsKey("remaining") ? count(task, "remaining") : count(task, "minutes"), Integer::sum);
        }
        return use.entrySet().stream().filter(entry -> entry.getValue() > budget(goal, entry.getKey()))
            .map(entry -> Map.<String, Object>of("date", entry.getKey().toString(), "deficit", entry.getValue() - budget(goal, entry.getKey()))).toList();
    }

    private void checkCapacity(Map<String, Object> goal, List<Map<String, Object>> tasks) {
        var loads = overloads(goal, tasks);
        if (!loads.isEmpty()) throw invalid(loads.getFirst().get("date") + " 超出预算 " + loads.getFirst().get("deficit") + " 分钟");
    }

    private int budget(Map<String, Object> goal, LocalDate date) {
        if (goal.get("exceptions") instanceof Map<?, ?> exceptions && exceptions.get(date.toString()) instanceof Number amount) {
            return amount.intValue();
        }
        return count(goal, "minutes");
    }

    private void withinGoal(Map<String, Object> goal, LocalDate day) {
        if (day.isBefore(date(string(goal, "start"))) || day.isAfter(date(string(goal, "deadline")))) {
            throw invalid("日期超出目标周期");
        }
    }

    private void revision(Map<String, Object> goal, Map<String, Object> input) {
        if (!Objects.equals(goal.get("revision"), input.get("baseRevision"))) {
            throw error(HttpStatus.CONFLICT, "计划已更新，请重新加载");
        }
    }

    private void bump(Map<String, Object> goal) {
        goal.put("revision", count(goal, "revision") + 1);
        put("goals", string(goal, "id"), goal);
    }

    private void history(Map<String, Object> goal, Map<String, Object> before, String reason, List<?> changes) {
        put("changes", string(goal, "id") + ":" + count(goal, "revision"),
            Map.of("goalId", goal.get("id"), "before", before, "after", goal, "reason", reason,
                "tasks", changes, "at", java.time.Instant.now().toString()));
    }

    private boolean pending(Map<String, Object> task) {
        return !Boolean.TRUE.equals(task.get("done")) && !Boolean.TRUE.equals(task.get("withdrawn"));
    }

    private List<Map<String, Object>> pending(String goalId) {
        return all("tasks").stream().filter(task -> goalId.equals(task.get("goalId")) && pending(task)).toList();
    }

    private List<Map<String, Object>> activities(String taskId) {
        return all("activities").stream().filter(item -> taskId.equals(item.get("taskId")))
            .sorted(Comparator.comparing((Map<String, Object> a) -> string(a, "date"))
                .thenComparingInt(a -> count(a, "sequence"))).toList();
    }

    private String packId(Map<String, Object> task) {
        return task.get("id") + ":" + task.get("contentRevision");
    }

    private List<Map<String, Object>> all(String kind) {
        return records.list(kind).stream().map(this::decode).toList();
    }

    private Map<String, Object> find(String kind, String id) {
        var body = records.get(kind, id);
        return body == null ? null : decode(body);
    }

    private Map<String, Object> get(String kind, String id) {
        var result = find(kind, id);
        if (result == null) throw error(HttpStatus.NOT_FOUND, "记录不存在");
        return result;
    }

    private Map<String, Object> decode(String value) {
        try { return json.readValue(value, new TypeReference<>() {}); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private void put(String kind, String id, Object value) {
        try { records.put(kind, id, json.writeValueAsString(value)); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }

    private LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Shanghai")); }
    private String uuid() { return UUID.randomUUID().toString(); }
    private String string(Map<String, Object> map, String field) {
        return map.get(field) instanceof String value ? value.trim() : "";
    }
    private String required(Map<String, Object> map, String field) {
        String value = string(map, field);
        if (value.isBlank() || value.length() > 4000) throw invalid(field + " 不能为空或超过 4000 字符");
        return value;
    }
    private int count(Map<String, Object> map, String field) {
        return map.get(field) instanceof Number value ? value.intValue() : 0;
    }
    private int number(Map<String, Object> map, String field, int min, int max) {
        if (!(map.get(field) instanceof Integer n) || n < min || n > max) throw invalid(field + " 超出允许范围");
        return n;
    }
    private LocalDate date(String raw) {
        try { return LocalDate.parse(raw); }
        catch (DateTimeParseException e) { throw invalid("日期格式无效"); }
    }
    private ResponseStatusException invalid(String reason) { return error(HttpStatus.UNPROCESSABLE_ENTITY, reason); }
    private ResponseStatusException error(HttpStatus status, String reason) { return new ResponseStatusException(status, reason); }
}
