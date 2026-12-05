"""Compare daily review context with synthetic data and no model requests."""
import argparse
import json
import re
import subprocess
from pathlib import Path

PLANNER = "server/src/main/java/pathless/Planner.java"
ROOT = Path(__file__).resolve().parents[2]


def prompt(source, method):
    relevant = source[source.index(f"private Map<String, Object> {method}("):]
    block = re.search(r'model\.ask\((?:"[^"]+", )?"""(.*?)"""', relevant, flags=re.S).group(1)
    return "\n".join(line.strip() for line in block.strip().splitlines()) + "\n"


def encode(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def estimate(text):
    # A simple proxy only. Provider-specific tokenization and chat framing differ.
    han = len(re.findall(r"[\u3400-\u9fff]", text))
    return han + (len(text) - han + 3) // 4


def fixture():
    goal = {"id": "goal-go", "title": "用 Go 写行数统计工具", "outcome": "通过样例和空文件测试。",
            "foundation": "会基本语法", "start": "2026-12-01", "deadline": "2026-12-05",
            "zone": "Asia/Shanghai", "minutes": 30, "revision": 12, "route": "先做一个能运行的工具",
            "unplannedMinutes": 0, "links": ["https://go.dev/"], "supplements": ["补充错误处理"]}
    pending = [
        {"id": f"task-{i}", "goalId": "goal-go", "title": title, "date": "2026-12-03",
         "minutes": 20, "remaining": 15, "standard": "通过给定样例", "kind": "coding", "outcome": "blocked",
         "firstStep": "打开上次完成的代码，运行现有样例并查看失败输出。",
         "exercise": "准备一个三行输入、一个空文件和一个超长行文件，然后逐个比对程序输出。",
         "originalDate": "2026-12-02", "originalMinutes": 20, "done": False, "contentRevision": 1}
        for i, title in enumerate(("读文件", "处理空文件", "检查超长行", "添加 CLI 参数", "整理测试"))
    ]
    comparison = {"remaining": 75, "budget": 60, "deficit": 15, "overloads": [], "blocked": True}
    old = {"goal": goal, "pending": pending, "comparison": {**comparison, "backlog": pending}}
    short_goal = {key: goal[key] for key in ("title", "outcome", "foundation", "route", "deadline", "minutes")}
    short_tasks = [{key: task[key] for key in ("id", "title", "date", "remaining", "outcome", "standard")}
                   for task in pending]
    new = {"goal": short_goal, "day": "2026-12-03", "idea": "", "remainingTaskCount": len(short_tasks),
           "tasks": short_tasks, "recentEvidence": [{"id": task["id"], "note": ""} for task in short_tasks[:4]],
           "comparison": comparison}
    return old, new


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="8972553")
    parser.add_argument("--requests", action="store_true", help="Print only the two synthetic messages and outputs.")
    args = parser.parse_args()
    baseline = subprocess.check_output(["git", "show", f"{args.base}:{PLANNER}"], cwd=ROOT).decode("utf-8")
    revised = (ROOT / PLANNER).read_text(encoding="utf-8")
    old, new = fixture()
    before = (prompt(baseline, "review"), old, {"advice": "先把空文件行为补齐，超长行稍后验证。"})
    after = (prompt(revised, "adjustmentDraft"), new,
             {"advice": "优先补空文件行为。", "changes": [{"id": "task-2", "date": "2026-12-04"}]})
    for label, (instructions, context, output) in zip(("before", "after"), (before, after), strict=True):
        if args.requests:
            print(encode({"version": label, "messages": [{"role": "system", "content": instructions},
                {"role": "user", "content": encode(context)}], "exampleOutput": output}))
        else:
            print(f"{label}: input bytes={len((instructions + encode(context)).encode('utf-8'))}, "
                  f"estimated input tokens={estimate(instructions + encode(context))}, "
                  f"estimated output tokens={estimate(encode(output))}")


if __name__ == "__main__":
    main()
