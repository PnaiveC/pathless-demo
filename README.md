# Pathless 学习工作台

登录后选择「继续学习」，直接进入当前步骤的[互动课程](docs/2026-12-17-interactive-learning.md)。首次生成需要配置模型。进度随任务保存在服务端，主练答错会进入拆解练习，过关后换场景。示例由模型推演，实际作品另行提交。无需安装 Agent 即可练习。

登录页可以直接进入 [Vue 3 体验课](http://127.0.0.1:5173/?trial=vue)。本机只启动 Web 即可练习，答案按预设规则检查，进度保存在当前浏览器。登录后，工作台会优先展示需要补练的步骤。打开已完成的步骤，选择「提交复习」即可保存新反馈。[推荐规则与验证记录](docs/2026-12-16-coach.md)

从学习目标到学习成果。比较路线、安排近期学习步骤，在资料库阅读讲解，在桌面 Agent 打开练习项目，再按完成标准评估成果。日期筛选和独立事项位于「学习安排」，归档与会员方案位于个人中心。

使用 Agent 0.2.3 或更新版本时，在学习步骤点「提交成果 → 从桌面 Agent 选取成果」。选择 UTF-8 文本、代码或带文字层的 PDF（最多 10 MB），编辑摘录并确认回传。网页收到后可单独请求 AI 评估，保存结果后在目标的「成果」查看。会员方案处于筹备阶段。

## 本机运行

Docker 默认的 `pathless` 是数据库超级用户。需要分离迁移与日常访问权限时，参阅[Docker 复验和分权运行说明](docs/2026-12-20-security.md)。

请在 `server/.env` 设置独立、非空的 `WORKBENCH_PASSWORD`，不要将开发服务暴露到公网。升级后需重新登录。Web 代理应保留原始 Host，浏览器通过同源 `/api` 访问。[本机安全配置与验证](docs/2026-12-20-security.md)

需要 Java 25 LTS、Maven、Node.js 26 LTS 和 Docker Compose。通过 `mvn -v` 与 `node -v` 确认终端使用的版本。在仓库根目录启动 PostgreSQL，再启动后端。

升级 JDK 后，请彻底退出并重开终端和 IDE。若 `mvn -v` 仍显示 Java 21 或编译报 `不支持发行版本 25`，在当前 PowerShell 中把 `JAVA_HOME` 指向本机 JDK 25 安装目录，再运行 `mvn -v`。例如，Zulu 的默认路径为 `$env:JAVA_HOME = 'C:\Program Files\Zulu\zulu-25'`。在 IDE 中同时检查 Maven 导入和运行使用的 JDK，然后重新加载 `server/pom.xml`。

```powershell
docker compose up -d db
Set-Location server
# 首次启动时执行 Copy-Item .env.example .env，然后按本机配置编辑 .env
mvn -U spring-boot:run
```

```powershell
npm --prefix web ci
npm --prefix agent ci
npm run dev:local
```

打开 [学习工作台](http://127.0.0.1:5173)。默认开发密码为 `pathless-dev`。后端启动时自动执行 Flyway 迁移。后端与网页均绑定本机回环地址。可在后端进程环境中用 `WORKBENCH_PASSWORD` 修改登录密码。已有 PostgreSQL 时，可用 `DB_PORT`、`DB_NAME`、`DB_PASSWORD` 配置后端，数据库用户为 `pathless`。

模型接入使用兼容 Chat Completions 的端点。启动后端前在本机设置 `MODEL_URL`（完整 Chat Completions 端点，也可填服务根地址或 /v1 基础地址）、`MODEL_NAME` 和 `MODEL_API_KEY`。凭据仅由后端读取。无模型时仍可添加想做的事、查看计划和记录结果。AI 推荐路线和证据评估需要模型配置。

支持的 DeepSeek 模型按场景配置思考档位。设置 `MODEL_REASONING_ROUTING_ENABLED=false` 并重启后端可恢复原请求参数和备料提示词。[配置与用量记录](docs/performance/ai-performance.md)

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

新建计划时可添加公开参考链接，或提供 TXT、Markdown 和带文字层的 PDF 中的选定摘录。参考网页的标题、原始网址、摘录和采用要点随计划保存。生成在后台进行，可以切换页面或重新登录后继续查看。网页读取失败时，可打开原页并粘贴摘录。如果本机代理为公开域名返回保留地址，请为该域名启用真实 DNS 解析。

任务预览的「准备的资料」集中提供主题链接、文件下载、生成练习单、资料和脚手架。三种材料可分别提交，后台最多同时生成两项。生成时仍可切页和记录结果，刷新后可返回原待办查看状态。可通过「还需要补充？」预览当前任务的 AI 修改，再确认应用。资料卡右上角的无边框同步图标可把本任务的可写入文件交给 Agent。第一次或内容更新时，在桌面预览并确认保存位置。同名冲突时可确认另存到任务目录的子目录。请从同一代码版本运行 Web 与 Agent。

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
- [2026-12-05 依赖与开发环境升级](docs/archive/2026-12-05-dependency-upgrade.md)

日期文字打开快捷期限，日历按钮选择具体日期。「新建计划」支持从「一周后」等文字预填截止日。待办卡三点菜单中的「编辑任务」可修改安排日期。侧栏计划旁的三点菜单可删除单个计划。个人中心的「重置计划」移除所有当前计划及关联待办，保留独立待办。「重置工作台」还会移除独立待办。个人中心可撤销最近一次移除。
