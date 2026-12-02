# 02｜系统架构设计

> 版本：V1.0 初步架构基线
> 架构风格：模块化单体 + 独立本地桌面 Agent
> 首发平台：Windows

## 1. 架构目标

- 快速完成个人可用的 MVP。
- 云端业务逻辑与本地文件操作分离。
- Web、Agent 和未来桌面工作台通过稳定契约协作。
- 避免第一版过早拆微服务。
- 保留后续移动端和桌面端演进空间。

## 2. 总体架构

``` text
                         ┌──────────────────────────┐
                         │       Web 工作台          │
                         │ Vue 3 + TypeScript + Vite│
                         └────────────┬─────────────┘
                                      │ REST API / SSE
                                      ▼
                         ┌──────────────────────────┐
                         │    Spring Boot 后端       │
                         │                          │
                         │ Goal / Plan / Task       │
                         │ Execution Pack           │
                         │ Activity / Assessment    │
                         │ AI Orchestration         │
                         │ Agent Integration        │
                         └───────┬─────────┬────────┘
                                 │         │
                                 ▼         ▼
                         ┌────────────┐ ┌────────────┐
                         │ PostgreSQL │ │ Model API  │
                         └────────────┘ └────────────┘

  Web 工作台 ──受保护 localhost API──> Windows Personal Agent
                                      ┌─────────────────────────┐
                                      │ Electron Desktop Host   │
                                      │  ┌───────────────────┐  │
                                      │  │ Vue 3 Renderer    │  │
                                      │  └─────────┬─────────┘  │
                                      │            │ IPC        │
                                      │  ┌─────────▼─────────┐  │
                                      │  │ Agent Core        │  │
                                      │  │ Tools / Permission│  │
                                      │  │ Workspace / Logs  │  │
                                      │  └───────────────────┘  │
                                      └─────────────────────────┘
```

## 3. 技术栈基线

### 3.1 Web 前端

- Vue 3
- TypeScript
- Vite
- Vue Router
- Pinia
- Axios 或等价 HTTP 客户端
- UI 组件库：Element Plus 或 Naive UI，待项目初始化时选择

### 3.2 云端后端

- Java
- Spring Boot
- MyBatis 或 MyBatis-Plus，待选择
- PostgreSQL
- Bean Validation
- 统一异常处理、日志和 API 响应结构

第一版采用模块化单体，不拆微服务。

### 3.3 AI 能力

第一版由 Java 后端直接调用模型 API。AI 能力在后端按业务模块封装，例如：

- GoalPlanningService
- TaskGenerationService
- ResourcePreparationService
- PlanAdjustmentService
- AssessmentService

AI 输出必须经过结构校验和业务规则校验，不能直接写数据库，也不能直接向本地 Agent 下达任意命令。

第一版暂不单独建设 Python AI 服务，也不强制使用复杂 Agent 框架。

### 3.4 本地 Agent

- Node.js + TypeScript
- Electron
- Vue 3 Renderer
- Zod 或同类 Schema 校验库
- electron-builder 打包
- 自动更新工具后置评估

Agent Core 第一版可以作为独立模块运行在 Electron
主进程中，不必一开始拆成独立 Node 进程。Core
必须能被独立单元测试，且不能依赖 Electron API。

### 3.5 后置技术

- uni-app：移动端后置。
- Tauri：第二版根据桌面整合需求重新评估。
- 托盘：后置。
- 自动更新：不作为 MVP 阻塞项。

## 4. 服务和数据边界

### 云端负责

- 用户、目标、阶段、计划、任务。
- 计划版本和执行记录。
- 评估结果。
- Execution Pack 的元数据、资料链接和必要摘要。
- AI 规划、生成、分析和调整。
- Agent 连接状态和授权元数据。

### 本地负责

- 用户授权的工作目录。
- 实际创建的文件和项目。
- 本地 Agent 配置。
- 本地操作日志。
- 必要的缓存和任务准备状态。

云端默认不需要保存用户整个本地项目。若要上传文件内容或代码，必须有明确的用户授权和产品说明。

## 5. 后端模块边界

建议 Spring Boot 模块化单体，包按业务域组织：

``` text
com.example.workbench
├── common/                 # 统一响应、异常、工具类
├── auth/                   # 认证与授权
├── goal/                   # 目标与阶段
├── plan/                   # 计划与计划版本
├── task/                   # 任务
├── execution/              # Execution Pack 与资源
├── activity/               # 行动记录
├── assessment/             # 评估
├── ai/                     # AI 调用与编排
└── agent/                  # 本地 Agent 接入
```

以上为建议结构，最终包名和模块拆分可以在项目初始化时微调。

## 6. 前后端通信

- Web 与 Spring Boot：优先 REST API。
- AI 长内容生成：必要时使用 SSE 推送生成进度或流式内容。
- Web 与本地 Agent：受保护的 localhost HTTP API。
- Electron Renderer 与主进程：通过 Preload 暴露的有限 IPC 方法。

IPC 和 HTTP 最终调用同一套 Agent Core
方法，不能维护两套不同的本地业务逻辑。

## 7. 本地 Agent 生命周期

第一版：

- 用户手动启动桌面 Agent。
- Agent 启动 Electron 窗口和 Core。
- 需要时启动仅监听回环地址的本地 HTTP 服务。
- Web 工作台通过配对流程连接 Agent。
- 用户关闭窗口时的行为需要明确：第一版可选择退出应用，不要求隐藏到托盘。
- 不要求开机自启。

后续：

- 托盘常驻。
- 开机启动。
- 自动更新。
- 崩溃恢复和更新回滚。

## 8. 安全原则

- Agent 本地 HTTP 服务只监听 `127.0.0.1`，不监听公网网卡。
- 不能只依赖 CORS；需要配对令牌、来源校验和请求授权。
- 对浏览器访问 localhost 的请求考虑 DNS
  rebinding、恶意网页访问等风险。
- 令牌应具备随机性、过期/撤销机制，避免长期明文暴露。
- Electron 开启 `contextIsolation`，关闭不必要的 `nodeIntegration`。
- Renderer 不直接获得 Node.js 文件系统权限。
- 所有本地文件操作限制在用户授权目录内，规范化路径并防止路径穿越。
- 覆盖、批量写入等有影响的操作需要预览和用户确认。
- 第一版禁止任意 shell 命令执行、任意脚本执行和自动系统配置。
- 本地操作记录至少记录时间、工具名、目标路径、结果和调用来源。

## 9. 部署建议

第一版可采用简单部署：

- Vue Web：静态资源托管或 Web 服务托管。
- Spring Boot：单个后端服务。
- PostgreSQL：托管数据库或单独部署。
- 模型 API：由后端安全调用，密钥不放在前端。
- Agent：Windows 安装包，用户本地运行。

不需要 Kubernetes、微服务注册中心或复杂消息队列作为 MVP 前置条件。
