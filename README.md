# 个人目标待办

面向个人开发学习的执行待办页。新建计划先比较两条路线，再为选定路线安排近期待办。中途有新想法可在原计划预览并应用变更。任务详情集中提供执行材料、完成标准和行动评估。项目使用 Vue、Spring Boot、PostgreSQL 和独立 Windows Agent。

## 本机运行

需要 Java 21、Maven、Node.js 22.13 或更高版本，以及 Docker Compose。在仓库根目录启动 PostgreSQL，再启动后端。

```powershell
docker compose up -d db
Set-Location server
# 首次启动时执行 Copy-Item .env.example .env，然后按本机配置编辑 .env
mvn spring-boot:run
```

```powershell
npm --prefix web ci
npm --prefix agent ci
npm run dev:local
```

打开 [待办页](http://127.0.0.1:5173)。默认开发密码为 `pathless-dev`。后端启动时自动执行 Flyway 迁移。后端与网页均绑定本机回环地址。可在后端进程环境中用 `WORKBENCH_PASSWORD` 修改登录密码。已有 PostgreSQL 时，可用 `DB_PORT`、`DB_NAME`、`DB_PASSWORD` 配置后端，数据库用户为 `pathless`。

模型接入使用兼容 Chat Completions 的端点。启动后端前在本机设置 `MODEL_URL`（完整 Chat Completions 端点，也可填服务根地址或 /v1 基础地址）、`MODEL_NAME` 和 `MODEL_API_KEY`。凭据仅由后端读取。无模型时仍可添加想做的事、查看计划和记录结果。AI 推荐路线和证据评估需要模型配置。

一键联调启动 Web（5173）和开发版 Agent（17832），在 `.pathless-dev` 下隔离保存文件和配置。用 `PATHLESS_WEB_PORT`、`PATHLESS_API_PORT`、`PATHLESS_AGENT_PORT` 分别修改 Web、后端代理和 Agent 端口。单独运行 Web 可用 `npm --prefix web run dev`，默认连接安装版 Agent（17831）。

在网页的任务详情点「打开练习项目」可进入本地任务目录。预览、添加文件和导出已完成任务放在「本地材料管理」中。以上流程请使用同一版本的 Web 与 Agent。

Web 与 Agent 跟随操作系统的浅色或深色外观。Agent 内可预览任务中的文本、代码和 PDF。Markdown、TXT 和 PDF 也可以交给系统默认应用打开。

## 安装 Windows Agent

在完成一个功能的验证后构建安装包。

```powershell
npm --prefix agent run package:win
```

运行 `agent/dist/PathlessAgent-Setup-<版本>.exe` 为当前用户安装。覆盖安装新版会保留任务关联与练习文件。安装程序在系统「文档」下创建 `pathless`。从开始菜单启动后，可在托盘打开工作台、开始今天下一项任务、切换练习目录或退出。Agent 默认配对 `http://127.0.0.1:5173`，网页来源变化时用 `WORKBENCH_ORIGIN` 指定。

## 从资料开始练习

新建计划时可添加一个 TXT、Markdown 或带文字层的 PDF，检查提取文字后再让 AI 使用。计划明细保留文件名和采用的要点。任务页可保存模板、添加本地文件、从允许跨域下载的直接链接保存文件，或生成带独立答案页的可打印练习。无法直接下载时，打开来源链接手动下载，再添加已有文件。

编码待办可从 Web 选择「打开练习项目」，首次创建确认一次，之后直接打开原目录。使用此入口需要 Agent 0.2.2。首次保存前需确认工作台配对及 Agent 的写入位置。任务目录按首次保存时的计划日期创建。从任务详情或「完成归档」可打开原文件、目录，文件移动后也可重新关联目录。已完成的任务可导出材料和来源到 ZIP，也可重新开始并保留原历史与目录。记录结果时，可选取本地文件的文字附到执行证据，再交给 AI 评估。

## 验证

```powershell
mvn -f server/pom.xml verify
npm --prefix web run build
npm --prefix agent test
```

- [项目基线与文档入口](docs/README.md)
- [开发交接与验收](docs/05-development-roadmap-and-acceptance.md)
- [Web 与 Agent 组件和操作](docs/ui-inventory.md)
- [AI 性能与用量记录](docs/performance/ai-performance.md)

日期文字打开快捷期限，日历按钮选择具体日期。「新建计划」支持从「一周后」等文字预填截止日。任务卡可推迟、取消或多选删除。侧栏计划旁的三点菜单可删除单个计划。「个人中心 → 设置 → 重置计划」移除所有当前计划及关联待办，保留独立待办。「重置工作台」还会移除独立待办。可以撤销最近一次移除。
