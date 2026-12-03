# 交互修复回归清单

- 日期控件先用 Escape 关闭快捷选项并恢复焦点，再关闭外层弹窗。保留中文期限和月末跨月用例。
- 登录格式错误返回 400，密码错误返回 401。任务不存在时，行动历史返回 404。
- GitHub CI 运行 Web 测试及构建、Java 21 测试和 Windows Agent 测试。配置位于 `.github/workflows/ci.yml`。
