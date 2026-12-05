# 2026-12-05 依赖与开发环境升级

| 范围 | 升级前 | 升级后 |
| --- | --- | --- |
| 本机 Node.js | 25.2.1 | 26.14.0 LTS，npm 11.21.3 |
| 本机 Java | 默认 Zulu 21.0.10，已安装 Zulu 25.0.1 | 默认 Zulu 25.0.5.1 LTS |
| GitHub CI | Node.js 24、Java 21 | Node.js 26、Java 25 |
| 服务端 | Spring Boot 3.5.8、MyBatis Starter 3.0.5 | Spring Boot 4.1.3、MyBatis Starter 4.1.0 |
| Web | Vue 3.5.24、Vite 7.2.2、Vue 插件 6.0.1 | Vue 3.5.47、Vite 7.3.8、Vue 插件 6.1.1 |
| Web 类型检查 | TypeScript 5.9.3、vue-tsc 3.1.5 | TypeScript 6.0.3、vue-tsc 3.3.14 |
| Windows Agent | Electron 40.8.0、electron-builder 26.18.0 | Electron 45.6.1、electron-builder 26.18.1 |

服务端直接迁移到 Spring Boot 4.1，改用 Web MVC 和 Flyway starter。业务代码使用 Jackson 3，启用 Boot 的 Jackson 2 默认行为兼容选项以延续原有 JSON 行为。PostgreSQL 保持 17 系列。

Electron 45 在首次开发启动时按需下载二进制。`glob`、`rimraf`、`inflight` 和 `boolean` 的弃用警告仍来自 electron-builder 的传递依赖。官方 npm 审计中，Web 和 Agent 的生产依赖均未报告漏洞。包含 Agent 开发依赖时，打包工具链仍报告 `tar`、`glob` 和 `minimatch` 相关漏洞，现有版本约束内的审计修复未能消除这些报告。

## 验证结果

- 本机用更新后的系统环境解析到 Node.js 26.14.0 和 Zulu 25.0.5.1。已打开的终端或 IDE 需要重启以载入新的 Java 环境变量。
- Web 和 Agent 均通过 `npm ci`。Web 通过 2 项测试和生产构建，Agent 通过 4 项测试。开发入口解析并下载了 Electron 45.6.1。Windows x64 NSIS 构建成功，打包后的 Agent 使用隔离配置启动并通过 `/status`。已有 Agent 的覆盖安装未执行。
- 服务端在 JDK 25 上通过 `mvn verify` 和 18 项测试，并生成可执行 JAR。隔离的 PostgreSQL 17.12 空库成功执行 Flyway V1、V2。写入测试 JSON 后重启服务，Flyway 校验既有迁移成功，登录后通过 API 读回原数据。验证使用临时数据库。

### 本机启动复验

旧终端继承的 `JAVA_HOME` 仍指向 Java 21，直接运行 `mvn spring-boot:run` 会在编译时报“不支持发行版本 25”。刷新当前终端的 `JAVA_HOME` 后，使用本机 Maven 配置和 `mvn -U spring-boot:run` 成功编译并启动，连接原有 PostgreSQL，Flyway 校验两条既有迁移，无新增迁移。

从仓库根目录重新执行两次 `npm ci` 和 `npm run dev:local`。浏览器通过 Vite 代理登录，计划与待办请求成功，进入「今日」页面。开发版 Agent 的 `/status` 返回 `ready`。README 已补充终端和 IDE 的 JDK 刷新及 Maven 重载步骤。
