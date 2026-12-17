package pathless;

import tools.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlannerTest {
    private final ObjectMapper json = new ObjectMapper();
    private final Model model = mock(Model.class);
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    private Planner planner;

    @BeforeEach
    void useInMemoryRecords() {
        var data = new HashMap<String, TreeMap<String, String>>();
        Records records = mock(Records.class);
        when(records.get(anyString(), anyString())).thenAnswer(call ->
            data.getOrDefault(call.getArgument(0), new TreeMap<>()).get(call.getArgument(1)));
        when(records.list(anyString())).thenAnswer(call ->
            new ArrayList<>(data.getOrDefault(call.getArgument(0), new TreeMap<>()).values()));
        doAnswer(call -> {
            data.computeIfAbsent(call.getArgument(0), kind -> new TreeMap<>()).put(call.getArgument(1), call.getArgument(2));
            return null;
        }).when(records).put(anyString(), anyString(), anyString());
        planner = new Planner(records, json, model);
    }

    @Test
    void assessmentChecksStructureAndPreservesLines() {
        var goal = goal(30, 0);
        String id = submit("tasks", null, null, Map.of("title", "搜索", "goalId", goal.get("id"),
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 25, "standard", "空查询")).get("id").toString();
        when(model.ask(eq("assessment"), anyString(), any())).thenReturn(
            json.readTree("""
                {"verdict":"partial","reason":["空查询","重试"],"next":["清空输入"]}
                """), json.readTree("""
                {"verdict":"met"}
                """), json.readTree("""
                {"verdict":"met","reason":["ok",{}]}
                """), json.readTree("""
                {"verdict":[],"reason":"ok"}
                """));
        var result = submit("tasks", id, "assessment", Map.of("evidence", "输入"));
        assertEquals("空查询\n重试", result.get("reason"));
        assertEquals("清空输入", result.get("next"));
        for (int i = 0; i < 3; i++)
            assertEquals(502, assertThrows(ResponseStatusException.class,
                () -> submit("tasks", id, "assessment", Map.of("evidence", "输入"))).getStatusCode().value());
    }

    @Test
    void lessonResumesAfterRepairAndRejectsStaleEvents() {
        var goal = goal(30, 0);
        String id = submit("tasks", null, null, Map.of("title", "搜索", "goalId", goal.get("id"),
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 25, "standard", "空查询")).get("id").toString();
        var q = Map.of("title","搜索","prompt","匹配","setup","关键词","options",List.of("a","b","c"),
            "answer",1,"feedback",List.of("a","b","c"),"hints",List.of("a","b"),"explanation","原理",
            "inputs",List.of("a","b"),"outputs",List.of("a","b"));
        when(model.ask(eq("lesson"), anyString(), any())).thenReturn(json.readTree("{}"),
            json.valueToTree(Map.of("questions",List.of(q,q,q))));
        assertThrows(ResponseStatusException.class, () -> submit("tasks", id, "lesson", Map.of()));
        var course = submit("tasks", id, "lesson", Map.of());
        int sequence = 0;
        for (int event : List.of(0,4,3,1,4,1,4,1,4)) {
            var input = Map.<String,Object>of("event",event,"sequence",sequence++,"version",course.get("version"));
            submit("tasks", id, "lesson", input);
            assertThrows(ResponseStatusException.class, () -> submit("tasks", id, "lesson", input));
        }
        assertEquals(3, submit("tasks", id, "lesson", Map.of()).get("index"));
        verify(model,times(2)).ask(eq("lesson"),anyString(),any());
        when(model.ask(eq("assessment"), anyString(), any())).thenReturn(json.readTree("""
            {"verdict":"partial","reason":"漏掉空关键词"}
            """));
        var assessment = submit("tasks", id, "assessment", Map.of("evidence", "输入"));
        submit("tasks", id, "activities", Map.of("date", today.toString(), "minutes", 5, "outcome", "done",
            "assessmentId", assessment.get("id"), "notes", "输入"));
        var repair = submit("tasks", id, "lesson", Map.of());
        assertNotEquals(course.get("version"), repair.get("version"));
        assertEquals(0, repair.get("sequence"));
        verify(model).ask(eq("lesson"),anyString(),argThat(arg -> arg.toString().contains("漏掉空关键词")));
    }

    @Test
    void practiceUpdatesFeedbackWithoutReopeningTheStep() throws Exception {
        var goal = goal(30, 0);
        String id = submit("tasks", null, null, Map.of("title", "搜索", "goalId", goal.get("id"),
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 25, "standard", "支持空查询")).get("id").toString();
        when(model.ask(eq("assessment"), anyString(), any())).thenReturn(
            json.readTree("""
                {"verdict":"partial","reason":"缺少空查询","next":"清空输入"}
                """), json.readTree("""
                {"verdict":"met","reason":"空查询展示全部"}
                """));
        for (String outcome : List.of("done", "practice")) {
            var result = submit("tasks", id, "assessment", Map.of("evidence", outcome));
            submit("tasks", id, "activities", Map.of("date", today.toString(), "minutes", 5, "outcome", outcome,
                "assessmentId", result.get("id"), "notes", outcome));
            var step = (Map<?, ?>) ((List<?>) planner.read("learning", null, null, null)).getFirst();
            assertEquals(true, step.get("done"));
            assertEquals(result.get("verdict"), ((Map<?, ?>) step.get("feedback")).get("verdict"));
        }
        verify(model).ask(eq("assessment"), anyString(), argThat(arg -> arg.toString().contains("清空输入")));
        submit("tasks", id, "reopen", Map.of());
        var step = (Map<?, ?>) ((List<?>) planner.read("learning", null, null, null)).getFirst();
        assertEquals(Map.of(), step.get("feedback"));
        assertEquals(2, ((List<?>) step.get("evidence")).size());
    }

    @Test
    void adjustmentsApplyOnlyAfterConfirmationAndReuseUnchangedContext() throws Exception {
        var goal = goal(30, 0);
        String goalId = goal.get("id").toString();
        var task = submit("tasks", null, null, Map.of("title", "Go 练习", "goalId", goalId,
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 25, "standard", "通过样例"));
        String id = task.get("id").toString();
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"advice":"替换练习","changes":[{"id":"%s","withdrawn":true},
              {"title":"标准输入","date":"%s","minutes":20,"standard":"通过样例","kind":"coding","firstStep":"读取 stdin"}]}
            """.formatted(id, today)));
        var input = Map.<String, Object>of("idea", "加标准输入，保持总时间");
        var draft = submit("goals", goalId, "adjustments", input);
        assertEquals(1, ((List<?>) planner.read("tasks", null, null, today.toString())).size());
        var current = (Map<?, ?>) planner.read("goals", goalId, null, null);
        planner.write(UUID.randomUUID().toString(), "PATCH", "tasks", id, null,
            Map.of("baseRevision", current.get("revision"), "startFeedback", "ready"));
        var repeated = submit("goals", goalId, "adjustments", input);
        assertNotEquals(draft.get("baseRevision"), repeated.get("baseRevision"));
        verify(model, times(1)).ask(anyString(), anyString(), any());
        submit("goals", goalId, "changes", Map.of("baseRevision", repeated.get("baseRevision"), "tasks", repeated.get("changes")));
        var visible = (List<?>) planner.read("tasks", null, null, today.toString());
        assertEquals(1, visible.size());
        assertEquals("标准输入", ((Map<?, ?>) visible.getFirst()).get("title"));
    }

    @Test
    void resetRejectsOlderPreviewEvenWhenWorkspaceWasEmpty() throws Exception {
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"title":"Go","route":"学习语法","tasks":[{"title":"读 Go","date":"%s","minutes":15,
                "standard":"通过样例","kind":"reading","firstStep":"打开样例","exercise":"运行一个示例"}]}
            """.formatted(today)));
        var preview = submit("plans", "preview", null, Map.of("idea", "学习 go"));
        verify(model).ask(eq("plan-first"), anyString(), any());
        submit("workspace", "remove", null, Map.of("mode", "reset", "confirmed", true));
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> submit("plans", "confirm", null, Map.of("previewId", preview.get("id")))).getStatusCode().value());
    }

    @Test
    void removesOnePlanOrAllPlansWhileKeepingIndependentTasksAndHistory() {
        var first = goal(30, 0);
        var second = goal(30, 0);
        String firstId = first.get("id").toString();
        String secondId = second.get("id").toString();
        var planned = submit("tasks", null, null, Map.of("title", "已完成练习", "goalId", firstId,
            "baseRevision", first.get("revision"), "date", today.toString(), "minutes", 20, "standard", "通过样例"));
        String taskId = planned.get("id").toString();
        var independent = submit("tasks", null, null, Map.of("title", "已完成独立练习", "date", today.toString()));
        String independentId = independent.get("id").toString();
        planner.write(UUID.randomUUID().toString(), "POST", "packs", "prepare", null, Map.of("taskId", taskId));
        var pack = planner.read("tasks", taskId, "pack", null);
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 15));
        submit("tasks", independentId, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 15));
        submit("tasks", null, null, Map.of("title", "独立待办", "date", today.toString()));
        assertEquals(Map.of("goals", 2, "tasks", 1L), planner.read("workspace", "resetPlans", null, null));
        assertEquals(Map.of("goals", 2, "tasks", 3L), planner.read("workspace", "reset", null, null));

        var unconfirmed = assertThrows(ResponseStatusException.class,
            () -> submit("workspace", "remove", null, Map.of("mode", "deletePlan", "goalId", firstId)));
        assertEquals(422, unconfirmed.getStatusCode().value());
        assertEquals("请先确认删除或重置", unconfirmed.getReason());
        assertEquals(Map.of("tasks", 1, "goals", 1), submit("workspace", "remove", null,
            Map.of("mode", "deletePlan", "goalId", firstId, "confirmed", true)));
        assertEquals(true, ((Map<?, ?>) planner.read("goals", firstId, null, null)).get("archived"));
        assertNotEquals(true, ((Map<?, ?>) planner.read("goals", secondId, null, null)).get("archived"));
        assertEquals(Set.of(independentId), archiveTaskIds());
        assertEquals(Map.of("goals", 1, "tasks", 0L), planner.read("workspace", "resetPlans", null, null));
        assertEquals(pack, planner.read("tasks", taskId, "pack", null));
        submit("workspace", "undo", null, Map.of());
        assertEquals(Set.of(taskId, independentId), archiveTaskIds());

        assertThrows(ResponseStatusException.class,
            () -> submit("workspace", "remove", null, Map.of("mode", "resetPlans")));
        assertEquals(Map.of("tasks", 1, "goals", 2), submit("workspace", "remove", null,
            Map.of("mode", "resetPlans", "confirmed", true)));
        var visible = (List<?>) planner.read("tasks", null, null, today.toString());
        assertEquals(2, visible.size());
        assertTrue(visible.stream().map(Map.class::cast).allMatch(task -> task.get("goalId") == null));
        assertEquals(Set.of(independentId), archiveTaskIds());
        submit("workspace", "undo", null, Map.of());
        assertEquals(1, ((List<?>) planner.read("tasks", taskId, "activities", null)).size());
        assertEquals(pack, planner.read("tasks", taskId, "pack", null));
        assertEquals(Set.of(taskId, independentId), archiveTaskIds());
        verifyNoInteractions(model);
    }

    @Test
    void archiveHidesAnArchivedPlansLegacyCompletedTask() {
        var goal = goal(30, 0);
        String goalId = goal.get("id").toString();
        var task = submit("tasks", null, null, Map.of("title", "已完成练习", "goalId", goalId,
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 20, "standard", "通过样例"));
        String taskId = task.get("id").toString();
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 15));
        var activeGoal = (Map<?, ?>) planner.read("goals", goalId, null, null);
        planner.write(UUID.randomUUID().toString(), "PATCH", "goals", goalId, null,
            Map.of("baseRevision", activeGoal.get("revision"), "archived", true));

        var oldTask = (Map<?, ?>) planner.read("tasks", taskId, null, null);
        assertNotEquals(true, oldTask.get("withdrawn"));
        assertTrue(archiveTaskIds().isEmpty());
        assertTrue(((List<?>) planner.read("tasks", null, null, today.toString())).isEmpty());
        assertEquals(1, ((List<?>) planner.read("tasks", taskId, "activities", null)).size());
    }

    private Set<Object> archiveTaskIds() {
        var ids = new HashSet<>();
        for (Object task : (List<?>) planner.read("archive", null, null, today.toString())) {
            ids.add(((Map<?, ?>) task).get("id"));
        }
        return ids;
    }

    @Test
    void retryingAPlanDeletionReplaysItsReceiptEvenAfterUndo() {
        var goal = goal(30, 0);
        String goalId = goal.get("id").toString();
        submit("tasks", null, null, Map.of("title", "计划练习", "goalId", goalId,
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 20, "standard", "通过样例"));
        var removal = Map.<String, Object>of("mode", "deletePlan", "goalId", goalId, "confirmed", true);
        String operation = UUID.randomUUID().toString();

        var receipt = planner.write(operation, "POST", "workspace", "remove", null, removal);
        assertEquals(Map.of("tasks", 1, "goals", 1), receipt);
        var archived = planner.read("goals", goalId, null, null);
        assertEquals(receipt, planner.write(operation, "POST", "workspace", "remove", null, removal));
        assertEquals(Map.of("tasks", 0, "goals", 0), submit("workspace", "remove", null, removal));
        assertEquals(archived, planner.read("goals", goalId, null, null));
        assertEquals(Map.of("tasks", 1, "goals", 1), submit("workspace", "undo", null, Map.of()));

        assertEquals(receipt, planner.write(operation, "POST", "workspace", "remove", null, removal));
        assertEquals(1, ((List<?>) planner.read("tasks", null, null, today.toString())).size());
        assertEquals(Map.of("available", false), planner.read("workspace", "undo", null, null));
    }

    @Test
    void canRestoreCancelledTasksAndAResetWithoutLosingActivities() {
        var goal = goal(30, 0);
        var task = submit("tasks", null, null, Map.of("title", "Go 练习", "goalId", goal.get("id"),
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 25, "standard", "通过样例"));
        String id = task.get("id").toString();
        submit("tasks", id, "activities", Map.of("date", today.toString(), "outcome", "partial",
            "minutes", 10, "remaining", 15, "notes", "空文件待验证"));
        assertEquals(1, submit("workspace", "remove", null, Map.of("mode", "cancel", "taskIds", List.of(id))).get("tasks"));
        assertTrue(((List<?>) planner.read("tasks", null, null, today.toString())).isEmpty());
        assertEquals(Map.of("available", true), planner.read("workspace", "undo", null, null));
        submit("workspace", "undo", null, Map.of());
        assertEquals(1, ((List<?>) planner.read("tasks", null, null, today.toString())).size());
        assertThrows(ResponseStatusException.class,
            () -> submit("workspace", "remove", null, Map.of("mode", "reset")));
        assertEquals(1, submit("workspace", "remove", null, Map.of("mode", "reset", "confirmed", true)).get("goals"));
        assertTrue(((List<?>) planner.read("tasks", null, null, today.toString())).isEmpty());
        submit("workspace", "undo", null, Map.of());
        assertEquals(1, ((List<?>) planner.read("tasks", id, "activities", null)).size());
        assertEquals(1, ((List<?>) planner.read("tasks", null, null, today.toString())).size());
        verifyNoInteractions(model);
    }

    @Test
    void recordsActivityOnceAndPreservesOriginalEstimateOnReschedule() {
        var goal = goal(45, 0);
        var task = submit("tasks", null, null, Map.of("title", "Go 练习", "goalId", goal.get("id"),
            "baseRevision", goal.get("revision"), "date", today.toString(), "minutes", 40, "standard", "通过样例"));
        String taskId = task.get("id").toString();
        String operation = UUID.randomUUID().toString();
        var partial = Map.<String, Object>of("date", today.toString(), "outcome", "partial",
            "minutes", 15, "remaining", 20, "notes", "空文件待验证");
        var first = planner.write(operation, "POST", "tasks", taskId, "activities", partial);
        assertEquals(first, planner.write(operation, "POST", "tasks", taskId, "activities", partial));
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 20));
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "practice", "minutes", 10));
        var history = (List<?>) planner.read("tasks", taskId, "activities", null);
        assertEquals(3, history.size());
        assertEquals(40, ((Map<?, ?>) history.get(1)).get("estimate"));
        var actual = (Map<?, ?>) planner.read("tasks", taskId, null, null);
        assertEquals(today.toString(), actual.get("completedOn"));
        assertEquals(0, actual.get("remaining"));
    }

    @Test
    void modelDraftDoesNotWriteTasksAndBudgetMustPassBeforeConfirmation() throws Exception {
        var goal = goal(30, 0);
        String id = goal.get("id").toString();
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"tasks":[{"title":"验证 Go 命令","date":"%s","minutes":45,"standard":"输出行数"}]}
            """.formatted(today)));
        var draft = submit("goals", id, "drafts", Map.of("date", today.toString()));
        assertEquals(0, ((List<?>) planner.read("tasks", null, null, today.toString())).size());
        var overload = (Map<?, ?>) ((List<?>) draft.get("overloads")).getFirst();
        assertEquals(15, overload.get("deficit"));
        assertEquals(422, assertThrows(ResponseStatusException.class,
            () -> submit("goals", id, "changes", draft)).getStatusCode().value());
        var edited = Map.<String, Object>of("baseRevision", goal.get("revision"),
            "tasks", List.of(Map.of("title", "验证 Go 命令", "date", today.toString(), "minutes", 30, "standard", "输出行数")));
        submit("goals", id, "changes", edited);
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> submit("goals", id, "changes", edited)).getStatusCode().value());
    }

    @Test
    void changedDateReusesMaterialsAndReviewDoesNotMoveTasks() throws Exception {
        var goal = goal(25, 15);
        String id = goal.get("id").toString();
        var task = submit("tasks", null, null, Map.of("title", "Go 练习", "goalId", id, "baseRevision", goal.get("revision"),
            "date", today.toString(), "minutes", 25, "standard", "输出行数", "kind", "coding", "needsTemplate", true));
        String taskId = task.get("id").toString();
        planner.write(UUID.randomUUID().toString(), "POST", "packs", "prepare", null, Map.of("taskId", taskId));
        var pack = planner.read("tasks", taskId, "pack", null);
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "partial",
            "minutes", 15, "remaining", 30, "notes", "空文件待验证"));
        var comparison = submit("goals", id, "reviews", Map.of("date", today.toString()));
        assertEquals(20, comparison.get("deficit"));
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("{\"advice\":\"延长目标截止日\"}"));
        var withSuggestion = Map.<String, Object>of("date", today.toString(), "suggest", true);
        submit("goals", id, "reviews", withSuggestion);
        submit("goals", id, "reviews", withSuggestion);
        verify(model, times(1)).ask(anyString(), anyString(), any());
        var before = (Map<?, ?>) planner.read("tasks", taskId, null, null);
        assertEquals(today.toString(), before.get("date"));
        submit("tasks", taskId, "activities", Map.of("date", today.toString(), "outcome", "partial", "minutes", 5, "remaining", 20, "notes", "已缩小余项"));
        var current = (Map<?, ?>) planner.read("goals", id, null, null);
        submit("goals", id, "changes", Map.of("baseRevision", current.get("revision"),
            "deadline", today.plusDays(2).toString(), "tasks", List.of()));
        current = (Map<?, ?>) planner.read("goals", id, null, null);
        planner.write(UUID.randomUUID().toString(), "PATCH", "tasks", taskId, null,
            Map.of("baseRevision", current.get("revision"), "date", today.plusDays(1).toString(), "minutes", 25));
        assertEquals(pack, planner.read("tasks", taskId, "pack", null));
    }

    @Test
    void confirmsOnlyChosenAbilitiesAndTheirLinks() throws Exception {
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"title":"Go", "route":"练习查找", "tasks":[
              {"title":"保留","date":"%s","minutes":15,"standard":["覆盖空数组"],"firstStep":"打开练习","exercise":"实现二分"},
              {"title":"跳过","date":"%s","minutes":15,"standard":"检查边界","firstStep":"阅读示例","exercise":"补用例"}
            ]}
            """.formatted(today, today)));
        var preview = submit("plans", "preview", null,
            Map.of("idea", "学 Go", "routeSelection", "练习查找", "links", List.of("https://go.dev/")));
        verify(model).ask(eq("plan-selected"), anyString(), any());
        assertTrue(((List<?>) planner.read("goals", null, null, null)).isEmpty());
        var accepted = submit("plans", "confirm", null, Map.of("previewId", preview.get("id"), "selections",
            List.of(Map.of("index", 0, "title", "改后的能力", "links", List.of("https://go.dev/tour/")))));
        var overview = (Map<?, ?>) planner.read("goals", accepted.get("id").toString(), "overview", null);
        var tasks = (List<?>) overview.get("tasks");
        assertEquals(1, tasks.size());
        var task = (Map<?, ?>) tasks.getFirst();
        assertEquals("改后的能力", task.get("title"));
        assertEquals(List.of("https://go.dev/tour/", "https://go.dev/"), task.get("links"));
        assertEquals(true, task.get("packReady"));
        assertEquals(today.toString(), task.get("date"));
        var action = submit("tasks", task.get("id").toString(), "activities", Map.of("date", today.toString(),
            "outcome", "partial", "minutes", 10, "feeling", "difficult"));
        assertEquals("difficult", action.get("feeling"));
        assertEquals(15, action.get("remaining"));
    }

    @Test
    void documentBasisSurvivesConfirmationAndCompletedTaskAppearsInArchive() throws Exception {
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"title":"离散结构","route":"从关系到闭包","sourceBasis":"采用第 2 章的关系与闭包",
             "tasks":[{"title":"算传递闭包","date":"%s","minutes":20,"standard":"给出关系矩阵",
             "firstStep":"写出集合","exercise":"求三个点上的闭包"}]}
            """.formatted(today)));
        var attachment = Map.of("name", "课程大纲.pdf", "text", "第 2 章：关系与闭包；课堂自用备注");
        var input = Map.<String, Object>of("idea", "复习离散结构", "source", attachment);
        String key = UUID.randomUUID().toString();
        var preview = (Map<?, ?>) planner.write(key, "POST", "plans", "preview", null, input);
        assertEquals(preview, planner.write(key, "POST", "plans", "preview", null, input));
        verify(model).ask(anyString(), anyString(), argThat(value -> value instanceof Map<?, ?> fields && attachment.equals(fields.get("source"))));
        assertFalse(preview.toString().contains("课堂自用备注"));
        var goal = submit("plans", "confirm", null, Map.of("previewId", preview.get("id")));
        assertEquals(Map.of("name", "课程大纲.pdf", "basis", "采用第 2 章的关系与闭包"), goal.get("source"));
        var tasks = (List<?>) planner.read("tasks", null, null, today.toString());
        String id = ((Map<?, ?>) tasks.getFirst()).get("id").toString();
        submit("tasks", id, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 20));
        var archive = (List<?>) planner.read("archive", null, null, today.withDayOfMonth(1).toString());
        assertEquals(id, ((Map<?, ?>) archive.getFirst()).get("id"));
        assertTrue(((List<?>) planner.read("archive", null, null, today.minusMonths(1).toString())).isEmpty());
        var reopened = submit("tasks", id, "reopen", Map.of());
        assertEquals(id, reopened.get("id"));
        assertEquals(false, reopened.get("done"));
        assertTrue(((List<?>) planner.read("archive", null, null, today.toString())).isEmpty());
        assertEquals(2, ((List<?>) planner.read("tasks", id, "activities", null)).size());
        submit("tasks", id, "activities", Map.of("date", today.toString(), "outcome", "done", "minutes", 20));
        assertEquals(1, ((List<?>) planner.read("archive", null, null, today.toString())).size());
    }

    @Test
    void generatesOneWorksheetPerTaskRevision() throws Exception {
        var task = submit("tasks", null, null, Map.of("title", "集合练习", "date", today.toString()));
        String id = task.get("id").toString();
        when(model.ask(anyString(), anyString(), any())).thenReturn(json.readTree("""
            {"title":"集合练习","problems":[{"question":"求交集","solution":"为空"},
             {"question":"求并集","solution":"为全集"},{"question":"求补集","solution":"为空"}]}
            """));
        var first = submit("tasks", id, "worksheet", Map.of());
        assertEquals(first, planner.read("tasks", id, "worksheet", null));
        assertEquals(first, submit("tasks", id, "worksheet", Map.of()));
        assertEquals(first, planner.generate("worksheet", id, "", Map.of()));
        verify(model, times(1)).ask(anyString(), anyString(), any());
        planner.generate("worksheet", id, "", Map.of("regeneration", UUID.randomUUID().toString()));
        verify(model, times(2)).ask(anyString(), anyString(), any());
    }

    private Map<String, Object> goal(int minutes, int unplanned) {
        return submit("goals", null, null, Map.of("title", "Go 目标", "minutes", minutes, "outcome", "统计行数",
            "foundation", "基础语法", "start", today.toString(), "deadline", today.plusDays(1).toString(),
            "unplannedMinutes", unplanned));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> submit(String kind, String id, String action, Map<String, Object> body) {
        return (Map<String, Object>) planner.write(UUID.randomUUID().toString(), "POST", kind, id, action, body);
    }
}
