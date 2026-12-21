#!/usr/bin/env python3
"""Autonomous DeepSeek-V4.1-Flash (deepseek-flash) agent loop with tool-calling.

Designed to act as Leader & Executor (explore, edit, run tests, fix until green)
without consuming Antigravity (agy) quota during the implementation/debug loop.
agy only invokes this script and performs Final Code Review on git diff + test logs.
"""

import argparse
import concurrent.futures
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

API_URL = "https://api.deepseek.com/chat/completions"
MODEL = "deepseek-flash"
MAX_OUTPUT_CHARS = 8000
COMMAND_HEAD_CHARS = 1500
COMMAND_TAIL_CHARS = 6000
KEEP_RECENT_MESSAGES = 6
PRUNE_TOOL_THRESHOLD = 350
PRUNE_TOOL_SUMMARY_CHARS = 300


def truncate(text: str, limit: int = MAX_OUTPUT_CHARS) -> str:
    if len(text) <= limit:
        return text
    half = limit // 2
    return f"{text[:half]}\n\n... [truncated {len(text) - limit} chars] ...\n\n{text[-half:]}"


def truncate_command_output(text: str, limit: int = MAX_OUTPUT_CHARS) -> str:
    """Keep exit code + tail (Gradle FAILURE/stacktrace) + small head when oversized."""
    if len(text) <= limit:
        return text
    first_line, _, rest = text.partition("\n")
    header = first_line if first_line.startswith("Exit code:") else ""
    body = rest if header else text
    head = body[:COMMAND_HEAD_CHARS]
    tail = body[-COMMAND_TAIL_CHARS:] if len(body) > COMMAND_TAIL_CHARS else body
    omitted = max(0, len(body) - len(head) - len(tail))
    prefix = f"{header}\n" if header else ""
    return (
        f"{prefix}{head}\n\n"
        f"... [truncated {omitted} chars of command output] ...\n\n"
        f"{tail}"
    )


def prune_messages(messages: list[dict]) -> list[dict]:
    """Return a pruned copy for the API request; the original list is never mutated.

    The most recent KEEP_RECENT_MESSAGES messages stay verbatim. Older role=='tool'
    messages longer than PRUNE_TOOL_THRESHOLD chars are replaced by a short head
    summary so stale exploration output does not bloat the context window.
    """
    if len(messages) <= KEEP_RECENT_MESSAGES:
        return list(messages)
    cutoff = len(messages) - KEEP_RECENT_MESSAGES
    pruned: list[dict] = []
    for idx, msg in enumerate(messages):
        if idx < cutoff and msg.get("role") == "tool":
            content = msg.get("content") or ""
            if isinstance(content, str) and len(content) > PRUNE_TOOL_THRESHOLD:
                replaced = dict(msg)
                replaced["content"] = (
                    f"[pruned older tool output] {content[:PRUNE_TOOL_SUMMARY_CHARS]}\n"
                    f"... [{len(content) - PRUNE_TOOL_SUMMARY_CHARS} chars omitted; re-run the tool if needed]"
                )
                pruned.append(replaced)
                continue
        pruned.append(msg)
    return pruned


def resolve_safe_path(workspace: Path, raw_path: str) -> Path:
    p = (workspace / raw_path).resolve() if not Path(raw_path).is_absolute() else Path(raw_path).resolve()
    ws_resolved = workspace.resolve()
    if p != ws_resolved and ws_resolved not in p.parents:
        raise ValueError(f"Path escapes workspace: {raw_path}")
    return p


def call_deepseek(api_key: str, messages: list[dict], tools: list[dict] | None = None, temperature: float = 0.2) -> dict:
    payload: dict = {
        "model": MODEL,
        "messages": messages,
        "temperature": temperature,
        "max_tokens": 8192,
    }
    if tools:
        payload["tools"] = tools
        payload["tool_choice"] = "auto"

    req = urllib.request.Request(
        API_URL,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Authorization": f"Bearer {api_key}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=180) as resp:
        return json.loads(resp.read().decode("utf-8"))


TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "list_files",
            "description": "List files under a relative directory in the workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "Relative directory path (default '.')"},
                    "max_depth": {"type": "integer", "description": "Max depth (default 3)"},
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "search_text",
            "description": "Search for a regex/text pattern using ripgrep (rg -n).",
            "parameters": {
                "type": "object",
                "properties": {
                    "pattern": {"type": "string", "description": "Pattern to search for"},
                    "path": {"type": "string", "description": "Relative path to search in (default '.')"},
                },
                "required": ["pattern"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "read_file",
            "description": "Read lines from a file with 1-indexed line numbers.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "File path"},
                    "start_line": {"type": "integer", "description": "1-indexed start line (default 1)"},
                    "end_line": {"type": "integer", "description": "1-indexed end line (default 300)"},
                },
                "required": ["path"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "replace_in_file",
            "description": "Replace an exact unique substring in an existing file.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "File path"},
                    "old_text": {"type": "string", "description": "Exact existing text to replace"},
                    "new_text": {"type": "string", "description": "Replacement text"},
                },
                "required": ["path", "old_text", "new_text"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "write_file",
            "description": "Create or overwrite a file in the workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "File path"},
                    "content": {"type": "string", "description": "Full file content"},
                },
                "required": ["path", "content"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "run_command",
            "description": "Run a shell command in the workspace (e.g., ./gradlew test, git diff).",
            "parameters": {
                "type": "object",
                "properties": {
                    "command": {"type": "string", "description": "Shell command to execute"},
                    "timeout": {"type": "integer", "description": "Timeout in seconds (default 300)"},
                },
                "required": ["command"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "parallel_deepseek_tasks",
            "description": "Run multiple independent read-only analysis/drafting prompts in parallel on deepseek-flash.",
            "parameters": {
                "type": "object",
                "properties": {
                    "tasks": {
                        "type": "array",
                        "items": {
                            "type": "object",
                            "properties": {
                                "name": {"type": "string"},
                                "prompt": {"type": "string"},
                                "files": {"type": "array", "items": {"type": "string"}},
                            },
                            "required": ["name", "prompt"],
                        },
                    }
                },
                "required": ["tasks"],
            },
        },
    },
]


def execute_tool(name: str, args: dict, workspace: Path, api_key: str) -> str:
    try:
        if name == "list_files":
            rel = args.get("path", ".")
            max_depth = int(args.get("max_depth", 3))
            target = resolve_safe_path(workspace, rel)
            proc = subprocess.run(
                ["find", str(target), "-maxdepth", str(max_depth), "-not", "-path", "*/.git/*"],
                capture_output=True, text=True, timeout=30
            )
            return truncate(proc.stdout or proc.stderr or "(empty)")

        if name == "search_text":
            pattern = args["pattern"]
            rel = args.get("path", ".")
            target = resolve_safe_path(workspace, rel)
            proc = subprocess.run(
                ["rg", "-n", "--max-count", "50", pattern, str(target)],
                capture_output=True, text=True, timeout=30
            )
            return truncate(proc.stdout or proc.stderr or "(no matches)")

        if name == "read_file":
            target = resolve_safe_path(workspace, args["path"])
            if not target.is_file():
                return f"Error: file not found: {args['path']}"
            start = max(1, int(args.get("start_line", 1)))
            end = max(start, int(args.get("end_line", start + 299)))
            lines = target.read_text(encoding="utf-8", errors="replace").splitlines()
            slice_lines = lines[start - 1 : end]
            numbered = [f"{i}: {line}" for i, line in enumerate(slice_lines, start=start)]
            return truncate("\n".join(numbered) or "(empty range)")

        if name == "replace_in_file":
            target = resolve_safe_path(workspace, args["path"])
            if not target.is_file():
                return f"Error: file not found: {args['path']}"
            text = target.read_text(encoding="utf-8")
            old_text = args["old_text"]
            count = text.count(old_text)
            if count == 0:
                return "Error: old_text not found in file."
            if count > 1:
                return f"Error: old_text matched {count} times; provide more surrounding context."
            target.write_text(text.replace(old_text, args["new_text"], 1), encoding="utf-8")
            return f"Updated {args['path']} successfully."

        if name == "write_file":
            target = resolve_safe_path(workspace, args["path"])
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(args["content"], encoding="utf-8")
            return f"Wrote {args['path']} ({len(args['content'])} chars)."

        if name == "run_command":
            cmd = args["command"]
            timeout = int(args.get("timeout", 300))
            proc = subprocess.run(
                cmd, shell=True, cwd=str(workspace),
                capture_output=True, text=True, timeout=timeout
            )
            combined = f"Exit code: {proc.returncode}\n"
            if proc.stdout:
                combined += f"--- STDOUT ---\n{proc.stdout}\n"
            if proc.stderr:
                combined += f"--- STDERR ---\n{proc.stderr}\n"
            return truncate_command_output(combined)

        if name == "parallel_deepseek_tasks":
            tasks = args.get("tasks", [])

            def run_one(t: dict) -> str:
                file_parts = []
                for fpath in t.get("files", []):
                    try:
                        p = resolve_safe_path(workspace, fpath)
                        if p.is_file():
                            file_parts.append(f"--- FILE: {fpath} ---\n{truncate(p.read_text(encoding='utf-8', errors='replace'), 12000)}")
                    except Exception as ex:
                        file_parts.append(f"--- FILE ERROR {fpath}: {ex} ---")
                user_msg = ("\n\n".join(file_parts) + "\n\n" + t["prompt"]).strip()
                resp = call_deepseek(
                    api_key,
                    [
                        {"role": "system", "content": "You are a concise DeepSeek-V4.1-Flash worker. Return exact findings."},
                        {"role": "user", "content": user_msg},
                    ],
                )
                content = resp.get("choices", [{}])[0].get("message", {}).get("content", "")
                return f"### Worker [{t['name']}]\n{content}"

            with concurrent.futures.ThreadPoolExecutor(max_workers=min(6, max(1, len(tasks)))) as pool:
                results = list(pool.map(run_one, tasks))
            return truncate("\n\n".join(results))

        return f"Unknown tool: {name}"
    except Exception as e:
        return f"Tool error ({name}): {e}"


SYSTEM_PROMPT = """You are the DeepSeek-V4.1-Flash Autonomous Leader & Executor for this repository.
Your goal is to complete the user's task end-to-end (explore -> plan -> implement -> run tests/build -> fix errors until passing) so Antigravity (agy) only needs to do a Final Code Review on git diff and test output.

Rules:
1. Explore first with `list_files`, `search_text`, `read_file`, or `parallel_deepseek_tasks`.
2. Preserve all existing comments and docstrings unrelated to your changes.
3. Prefer `replace_in_file` for targeted edits; use `write_file` only for new files or full rewrites.
4. After editing, ALWAYS run the relevant tests/build via `run_command` and fix any failures until they pass.
5. Never bump versions, tag, or `git push` unless explicitly instructed.
6. End with a concise final report containing:
   - Modified files
   - Summary of changes
   - Exact verification command(s) and pass/fail output.
"""


def main() -> int:
    parser = argparse.ArgumentParser(description="Autonomous DeepSeek-V4.1-Flash agent loop.")
    parser.add_argument("task", nargs="?", help="Task prompt (or pass via stdin).")
    parser.add_argument("-w", "--workspace", default=os.getcwd(), help="Workspace directory")
    parser.add_argument("--max-steps", type=int, default=14, help="Max tool-calling iterations")
    parser.add_argument("-q", "--quiet", action="store_true", help="Suppress step progress logs on stderr")
    args = parser.parse_args()

    api_key = os.environ.get("DEEPSEEK_API_KEY", "")
    if not api_key:
        print("Error: DEEPSEEK_API_KEY is not set.", file=sys.stderr)
        return 1

    task_text = args.task
    if not task_text and not sys.stdin.isatty():
        task_text = sys.stdin.read().strip()
    if not task_text:
        print("Error: provide a task prompt or pipe via stdin.", file=sys.stderr)
        return 1

    workspace = Path(args.workspace).resolve()
    messages: list[dict] = [
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": f"Workspace: {workspace}\n\nTask:\n{task_text}"},
    ]

    for step in range(1, args.max_steps + 1):
        try:
            resp = call_deepseek(api_key, prune_messages(messages), tools=TOOLS)
        except urllib.error.HTTPError as e:
            print(f"HTTP {e.code}: {e.read().decode('utf-8', errors='replace')}", file=sys.stderr)
            return 1
        except Exception as e:
            print(f"API error: {e}", file=sys.stderr)
            return 1

        msg = resp.get("choices", [{}])[0].get("message", {})
        messages.append(msg)
        tool_calls = msg.get("tool_calls") or []

        if not tool_calls:
            print(msg.get("content", ""))
            return 0

        for tc in tool_calls:
            fn = tc.get("function", {})
            fn_name = fn.get("name", "")
            try:
                fn_args = json.loads(fn.get("arguments") or "{}")
            except json.JSONDecodeError:
                fn_args = {}

            if not args.quiet:
                print(f"[step {step}/{args.max_steps}] -> {fn_name}({list(fn_args.keys())})", file=sys.stderr)

            result = execute_tool(fn_name, fn_args, workspace, api_key)
            messages.append({
                "role": "tool",
                "tool_call_id": tc["id"],
                "content": result,
            })

    print(f"Reached max steps ({args.max_steps}) without final answer.", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
