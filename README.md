# 个人目标执行工作台

面向个人开发学习的 MVP。项目使用 Vue、Spring Boot、PostgreSQL 和独立 Windows Agent。

## 本机运行

需要 Java 21、Maven、Node.js 和 Docker Compose。在仓库根目录启动 PostgreSQL，再分别启动后端和网页。

```powershell
docker compose up -d db
mvn -f server/pom.xml spring-boot:run
```

```powershell
npm --prefix web ci
npm --prefix web run dev
```

打开 [工作台](http://127.0.0.1:5173)。默认开发密码为 `pathless-dev`。后端启动时自动执行 Flyway 迁移。后端与网页均绑定本机回环地址。可在后端进程环境中用 `WORKBENCH_PASSWORD` 修改登录密码。已有 PostgreSQL 时，可用 `DB_PORT`、`DB_NAME`、`DB_PASSWORD` 配置后端，数据库用户为 `pathless`。

模型接入使用兼容 Chat Completions 的端点。启动后端前在本机设置 `MODEL_URL`（完整端点）、`MODEL_NAME` 和 `MODEL_API_KEY`。凭据仅由后端读取。手动安排、日结统计和内置 Go 备料可在无模型配置时使用。

Agent 在 Windows 可独立启动，默认与 `http://127.0.0.1:5173` 配对。网页来源变化时，在 Agent 进程中设置 `WORKBENCH_ORIGIN`。

```powershell
npm --prefix agent ci
npm --prefix agent start
npm --prefix agent run package:win
```

打包结果位于 `agent/dist/PathlessAgent-win32-x64/PathlessAgent.exe`。打开工作台中的编码任务并准备模板，点「在 Agent 中预览」，然后在桌面选择目录并确认。也可直接复制模板。

## 验证

```powershell
mvn -f server/pom.xml verify
npm --prefix web run build
npm --prefix agent test
```

- [项目基线与文档入口](docs/README.md)
- [MVP 开发路线与验收](docs/05-development-roadmap-and-acceptance.md)
