# 04｜领域模型、数据库与 API 草案

> 版本：V1.0 初步草案\
> 注意：字段和接口尚未经过原型验证，开发前需结合实际用例调整。

## 1. 核心领域对象

| 对象 | 含义 |
| --- | --- |
| Goal | 用户想实现的目标 |
| Stage | 目标路线中的阶段或里程碑 |
| Plan | 某一规划主题或规划周期 |
| PlanVersion | Plan 的一次具体版本 |
| Task | 需要执行的具体事项 |
| ExecutionPack | 完成 Task 所需的资料、文件、练习和入口 |
| Resource | 网页、文档、视频、资料摘要等 |
| Activity | 一次真实发生的行动 |
| Assessment | 对任务、行动或阶段结果的评估 |
| AgentDevice | 用户本地 Agent 的设备与配对信息 |

## 2. 领域关系原则

```text
Goal 1 ───── * Stage

Plan 1 ───── * PlanVersion

PlanVersion * ───── * Task
（一个版本包含多个任务；任务可在不同版本中被重新安排）

Task 0..1 ───── 1 Goal
（Task 可不属于任何 Goal）

Task 1 ───── 0..1 ExecutionPack
ExecutionPack 1 ───── * Resource

Task 1 ───── * Activity

Task / Activity / Stage ───── * Assessment
（具体评估关联方式可按评估类型细化）
```

重要规则：

- Goal 和 Task 不要求严格树状从属。
- V1 允许多个独立 Goal，但不做跨 Goal 复杂优化。
- Task 可以独立存在。
- 同一 Task 可以多次执行。
- Activity 记录真实发生的行动，不因计划版本变化而修改。
- PlanVersion 保存当时的安排，不能被新计划覆盖。
- 重复复习和重复练习是有效 Activity，不做名称去重。

## 3. 核心表设计初稿

### goal

建议字段：

- id
- name
- description
- goal_type
- target_outcome
- start_date
- target_date（可空）
- status
- created_at
- updated_at

### stage

- id
- goal_id
- name
- description
- expected_outcome
- planned_start
- planned_end
- status
- sort_order

### plan

- id
- name
- plan_scope
- related_goal_id（可空）
- current_version_id（可空）
- status
- created_at
- updated_at

### plan_version

- id
- plan_id
- version_number
- start_date
- end_date
- generation_reason
- user_confirmed
- created_at

任务在版本中的安排建议使用关联表 `plan_version_task`： - id -
plan_version_id - task_id - planned_date（可空） - planned_order -
planned_duration_minutes - planned_status_snapshot（如确有必要） - notes

### task

- id
- title
- description
- goal_id（可空）
- stage_id（可空）
- task_type
- priority
- status
- estimated_duration_minutes
- due_date（可空）
- completion_criteria
- repeatable
- created_by（user/ai）
- created_at
- updated_at

### execution_pack

- id
- task_id
- status
- summary
- preparation_version
- created_at
- updated_at

### resource

- id
- execution_pack_id
- resource_type
- title
- url（可空）
- local_relative_path（可空）
- summary
- metadata_json
- created_at

### activity

- id
- task_id
- started_at（可空）
- ended_at（可空）
- duration_minutes（可空）
- activity_type
- description
- actual_output
- result_summary
- user_feedback
- created_at

### assessment

- id
- target_type
- target_id
- assessment_type
- score（可空）
- result
- evidence_json
- assessed_by（AI/user/system）
- confidence（可空）
- created_at

### agent_device

- id
- user_id
- device_name
- agent_version
- pairing_status
- last_seen_at
- created_at

## 4. 状态建议

Task 状态： - TODO：待开始 - IN_PROGRESS：进行中 - COMPLETED：已完成 -
PARTIALLY_COMPLETED：部分完成 - NOT_COMPLETED：未完成 - BLOCKED：受阻 -
CANCELLED：已取消

注意：超额完成不一定是 Task 状态。Task 可以是 COMPLETED，同时
Activity.actual_output 记录实际完成量超过计划的部分。

## 5. 动态规划的数据原则

重新规划时： 1. 创建新的 PlanVersion。 2. 不覆盖旧 PlanVersion。 3. Task
可以在新版本中被重新安排。 4. Activity 始终保留真实发生的时间和结果。 5.
对任务内容发生实质变化的情况，考虑新建 Task
或记录变更历史，避免历史统计失真。 6.
记录生成新版本的原因，例如用户调整、超额完成、未完成、受阻或评估结果变化。

## 6. API 设计约定

建议： - RESTful JSON API。 - `/api/v1` 作为版本前缀。 -
统一错误结构。 - 请求支持幂等键的场景应明确设计。 - 日期时间统一采用 ISO
8601，明确时区策略。 - AI 生成接口区分"生成草案"和"用户确认保存"。

统一响应示例（草案）：

``` json
{
  "success": true,
  "data": {},
  "error": null,
  "requestId": "..."
}
```

## 7. 核心 API 草案

### Goal

- `POST /api/v1/goals`
- `GET /api/v1/goals`
- `GET /api/v1/goals/{goalId}`
- `PATCH /api/v1/goals/{goalId}`
- `DELETE /api/v1/goals/{goalId}`

### Plan

- `POST /api/v1/plans/generate`：生成计划草案
- `POST /api/v1/plans`：保存用户确认的计划
- `GET /api/v1/plans/{planId}`
- `GET /api/v1/plans/{planId}/versions`
- `POST /api/v1/plans/{planId}/adjustments/generate`：生成调整建议
- `POST /api/v1/plans/{planId}/versions/{versionId}/confirm`

### Task

- `POST /api/v1/tasks`
- `GET /api/v1/tasks`
- `GET /api/v1/tasks/{taskId}`
- `PATCH /api/v1/tasks/{taskId}`
- `POST /api/v1/tasks/{taskId}/complete`
- `POST /api/v1/tasks/{taskId}/cancel`

### Execution Pack

- `POST /api/v1/tasks/{taskId}/execution-pack/generate`
- `GET /api/v1/tasks/{taskId}/execution-pack`
- `PATCH /api/v1/execution-packs/{packId}`

### Activity / Assessment

- `POST /api/v1/tasks/{taskId}/activities`
- `GET /api/v1/tasks/{taskId}/activities`
- `POST /api/v1/assessments`
- `GET /api/v1/tasks/{taskId}/assessments`

### Agent

- `POST /api/v1/agent/pairing-sessions`
- `POST /api/v1/agent/pairing-sessions/{sessionId}/confirm`
- `GET /api/v1/agent/devices`
- `DELETE /api/v1/agent/devices/{deviceId}`

以上云端 Agent 配对 API 只是草案。Web 到本地 Agent 的 localhost API
是另一组接口，不应与云端 AgentDevice API 混为一谈。

## 8. AI 结构化输出

AI 生成计划和任务时，优先要求结构化 JSON： - 计划基本信息。 -
阶段或任务列表。 - 任务依赖（V1 仅在必要时支持简单依赖）。 -
预计时间和难度。 - 完成标准。 - 资源准备建议。 - 生成依据和不确定性。

后端必须验证： - 必填字段。 - 时间范围。 - 任务总量与用户可用时间。 -
任务重复和明显冲突。 - 任务是否超出用户目标范围。

AI 输出只是草案，用户确认后才成为正式计划。
