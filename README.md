# 个人目标待办

面向个人开发学习的执行待办页。首页展示当天统计和任务卡片，左栏可新建计划、补充已有计划或打开计划明细。任务详情集中提供执行材料、完成标准和行动评估。项目使用 Vue、Spring Boot、PostgreSQL 和独立 Windows Agent。

## 本机运行

需要 Java 21、Maven、Node.js 和 Docker Compose。在仓库根目录启动 PostgreSQL，再分别启动后端和网页。

```powershell
# Copy-Item .env.example .env # 首次启动前复制环境变量模版,并配置自己的
docker compose up -d db
mvn -f server/pom.xml spring-boot:run
```

```powershell
npm --prefix web ci
npm --prefix web run dev
```

打开 [待办页](http://127.0.0.1:5173)。默认开发密码为 `pathless-dev`。后端启动时自动执行 Flyway 迁移。后端与网页均绑定本机回环地址。可在后端进程环境中用 `WORKBENCH_PASSWORD` 修改登录密码。已有 PostgreSQL 时，可用 `DB_PORT`、`DB_NAME`、`DB_PASSWORD` 配置后端，数据库用户为 `pathless`。

模型接入使用兼容 Chat Completions 的端点。启动后端前在本机设置 `MODEL_URL`（完整 Chat Completions 端点，也可填服务根地址或 /v1 基础地址）、`MODEL_NAME` 和 `MODEL_API_KEY`。凭据仅由后端读取。无模型时仍可添加想做的事、查看计划和记录结果。AI 推荐路线和证据评估需要模型配置。

Agent 在 Windows 可独立启动，默认与 `http://127.0.0.1:5173` 配对。网页来源变化时，在 Agent 进程中设置 `WORKBENCH_ORIGIN`。

```powershell
npm --prefix agent ci
npm --prefix agent start
npm --prefix agent run package:win
```

打包结果位于 `agent/dist/PathlessAgent-win32-x64/PathlessAgent.exe`。打开待办页中的编码任务并准备模板，点「在 Agent 中预览」，然后在桌面选择目录并确认。也可直接复制模板。

## 验证

```powershell
mvn -f server/pom.xml verify
npm --prefix web run build
npm --prefix agent test
```

- [项目基线与文档入口](docs/README.md)
- [MVP 开发路线与验收](docs/05-development-roadmap-and-acceptance.md)

日期字段点击日期文字可选快捷期限，点右边日历可挑具体日期。「新建计划」支持从「一周后」等时间描述预填截止日。生成计划后选中或编辑能力条目，再确认分配待办。计划链接在相关待办中显示，单项待办也支持自己的链接。点「个人中心」可退出登录。
