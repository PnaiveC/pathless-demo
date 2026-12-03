# 前端开发技能

项目级技能位于 `.agents/skills/`。重新打开此项目的 Codex 会话后可从技能列表调用，也可直接读取入口文件。

| 技能 | 入口 | 用途 |
| --- | --- | --- |
| UI/UX Pro Max | [SKILL.md](../.agents/skills/ui-ux-pro-max/SKILL.md) | 页面设计、可访问性和 Vue 建议。Windows 上用 `python` 运行查询脚本。 |
| Motion | [SKILL.md](../.agents/skills/motion/SKILL.md) | Vue 动画设计与实现。项目内置官方 Vue 参考，`web` 通过锁文件安装 `motion-v`。 |
| Playwright CLI | [SKILL.md](../.agents/skills/playwright-cli/SKILL.md) | 浏览器交互和页面验收。本机已装 `@playwright/cli`，可用 `--browser msedge`。其他开发机可按需安装 CLI 和浏览器。 |

已验证 UI/UX 查询脚本可以返回可访问性建议，Playwright 可以用 Edge 打开页面并读取快照，`npm --prefix web run build` 通过。
