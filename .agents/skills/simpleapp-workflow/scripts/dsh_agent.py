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
import threading
import urllib.error
import urllib.request
import uuid
from pathlib import Path

API_URL = "https://api.deepseek.com/chat/completions"
MODEL = "deepseek-flash"
PROVIDERS = {
    "deepseek": {
        "url": "https://api.deepseek.com/chat/completions",
        "model": "deepseek-flash",
        "model_env": "DEEPSEEK_MODEL",
        "key_env": "DEEPSEEK_API_KEY",
    },
    "openrouter": {
        "url": "https://openrouter.ai/api/v1/chat/completions",
        "model": "openrouter/free",
        "model_env": "OPENROUTER_MODEL",
        "key_env": "OPENROUTER_API_KEY",
    },
}
FALLBACK_HTTP_CODES = {401, 402, 403, 404, 408, 429, 500, 502, 503, 504}

# 3-tier workflow:
#   Tier 1: 50/50 deepseek-flash (effort=low) <-> openrouter/free
#   Tier 2 (hard): deepseek-flash with effort=high (--hard / --hard-after-steps)
#   Tier 3 (stuck): openrouter/auto-code (--code / --code-after-steps), deepseek fallback
# NOTE: "openrouter/code" is NOT a valid OpenRouter model ID; "openrouter/auto-code" is the code router.
CODE_MODEL = os.environ.get("OPENROUTER_CODE_MODEL", "openrouter/auto-code")
DEEPSEEK_MAX_TOKENS = int(os.environ.get("DEEPSEEK_MAX_TOKENS", "2048"))
OPENROUTER_FREE_MAX_TOKENS = int(os.environ.get("OPENROUTER_FREE_MAX_TOKENS", "2048"))
OPENROUTER_CODE_MAX_TOKENS = int(os.environ.get("OPENROUTER_CODE_MAX_TOKENS", "8192"))
DEFAULT_EFFORT = os.environ.get("DSH_EFFORT", "low")
HARD_EFFORT = os.environ.get("DSH_HARD_EFFORT", "high")
CURRENT_EFFORT = DEFAULT_EFFORT  # raised to HARD_EFFORT when Tier 2 is active

LOG_PATH = os.environ.get("DSH_LOG_FILE", os.path.expanduser("~/.dsh_agent.log"))
TASK_NAME = ""
USAGE: dict[str, int] = {}
FALLBACKS: list[str] = []
# worker/task label -> {"provider:model": count}; guarded by _USAGE_LOCK (workers run in threads)
WORKER_USAGE: dict[str, dict[str, int]] = {}
_USAGE_LOCK = threading.Lock()


def log_event(text: str) -> None:
    """Append a timestamped line to the log file (watch with: tail -f ~/.dsh_agent.log)."""
    try:
        import datetime
        with open(LOG_PATH, "a", encoding="utf-8") as f:
            f.write(f"{datetime.datetime.now().isoformat(timespec='seconds')} {text}\n")
    except OSError:
        pass


def count_usage(name: str, model: str, usage: dict | None = None, label: str = "") -> None:
    """Count an API call; `label` marks calls made by a parallel worker/task."""
    with _USAGE_LOCK:
        USAGE[name] = USAGE.get(name, 0) + 1
        if label:
            bucket = WORKER_USAGE.setdefault(label, {})
            key = f"{name}:{model}"
            bucket[key] = bucket.get(key, 0) + 1
    tok = ""
    if usage:
        tok = f" tokens={usage.get('total_tokens', '?')}"
    worker_info = f" [worker={label}]" if label else ""
    log_event(f"[call] [task={TASK_NAME}]{worker_info} {name}:{model}{tok}")


def resolve_used_model(used: str, primary: dict | None, fallback: dict | None) -> str:
    """Map the provider name actually used back to its concrete model ID."""
    if primary and used == primary.get("name"):
        return primary.get("model", "")
    if fallback and used == fallback.get("name"):
        return fallback.get("model", "")
    if primary:
        return primary.get("model", "")
    return ""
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


def build_provider_config(
    provider: str,
    model_override: str = "",
    url_override: str = "",
    key_env_override: str = "",
    session_id: str = "",
) -> dict:
    base = PROVIDERS[provider]
    key_env = key_env_override or base["key_env"]
    model = model_override or os.environ.get(base["model_env"], "") or base["model"]
    url = url_override or base["url"]
    headers: dict[str, str] = {}
    if provider == "openrouter":
        referer = os.environ.get("OPENROUTER_REFERER", "")
        title = os.environ.get("OPENROUTER_TITLE", "dsh-agent")
        if referer:
            headers["HTTP-Referer"] = referer
        if title:
            headers["X-Title"] = title
    return {
        "name": provider,
        "url": url,
        "model": model,
        "key_env": key_env,
        "api_key": os.environ.get(key_env, ""),
        "headers": headers,
    }


def call_deepseek(
    api_key: str,
    messages: list[dict],
    tools: list[dict] | None = None,
    temperature: float = 0.2,
    *,
    api_url: str = API_URL,
    model: str = MODEL,
    extra_headers: dict[str, str] | None = None,
) -> dict:
    payload: dict = {
        "model": model,
        "messages": messages,
        "temperature": temperature,
        "max_tokens": (
            OPENROUTER_FREE_MAX_TOKENS if model == "openrouter/free"
            else DEEPSEEK_MAX_TOKENS if "api.deepseek.com" in api_url
            else OPENROUTER_CODE_MAX_TOKENS
        ),
    }
    if CURRENT_EFFORT and CURRENT_EFFORT != "none" and model == "deepseek-flash" and "api.deepseek.com" in api_url:
        payload["effort"] = CURRENT_EFFORT
        # DeepSeek thinking mode requires reasoning_content on every assistant message
        # (messages produced by other providers/non-thinking calls lack it).
        payload["messages"] = [
            {**m, "reasoning_content": m.get("reasoning_content") or ""} if m.get("role") == "assistant" else m
            for m in messages
        ]
    if tools:
        payload["tools"] = tools
        payload["tool_choice"] = "auto"

    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
    }
    if extra_headers:
        headers.update(extra_headers)

    req = urllib.request.Request(
        api_url,
        data=json.dumps(payload).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=180) as resp:
        return json.loads(resp.read().decode("utf-8"))


def call_with_fallback(
    primary: dict,
    fallback: dict | None,
    messages: list[dict],
    tools: list[dict] | None = None,
    temperature: float = 0.2,
    quiet: bool = False,
    worker_label: str = "",
) -> tuple[dict, str]:
    try:
        resp = call_deepseek(
            primary["api_key"],
            messages,
            tools=tools,
            temperature=temperature,
            api_url=primary["url"],
            model=primary["model"],
            extra_headers=primary["headers"],
        )
        count_usage(primary["name"], primary["model"], resp.get("usage"), label=worker_label)
        return resp, primary["name"]
    except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError) as e:
        should_fallback = (
            e.code in FALLBACK_HTTP_CODES
            if isinstance(e, urllib.error.HTTPError)
            else True
        )
        if fallback and fallback["api_key"] and should_fallback:
            err_label = f"HTTP {e.code}" if isinstance(e, urllib.error.HTTPError) else type(e).__name__
            FALLBACKS.append(f"{primary['name']}->{fallback['name']} ({err_label})")
            log_event(f"[fallback] [task={TASK_NAME}] {primary['name']} {err_label} -> {fallback['name']}")
            if not quiet:
                print(
                    f"[fallback] [task={TASK_NAME}] {primary['name']} failed ({err_label}); retrying on {fallback['name']} ({fallback['model']})",
                    file=sys.stderr,
                )
            resp = call_deepseek(
                fallback["api_key"],
                messages,
                tools=tools,
                temperature=temperature,
                api_url=fallback["url"],
                model=fallback["model"],
                extra_headers=fallback["headers"],
            )
            count_usage(fallback["name"], fallback["model"], resp.get("usage"), label=worker_label)
            return resp, fallback["name"]
        raise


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


def execute_tool(
    name: str,
    args: dict,
    workspace: Path,
    api_key: str,
    *,
    primary: dict | None = None,
    fallback: dict | None = None,
    split_parallel: bool = False,
    quiet: bool = False,
) -> str:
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
            tasks = args.tasks if hasattr(args, "tasks") else args.get("tasks", [])
            worker_primary = primary or {
                "name": "deepseek",
                "url": API_URL,
                "model": MODEL,
                "api_key": api_key,
                "headers": {},
            }

            def run_one(item: tuple[int, dict]) -> str:
                idx, t = item
                # Split parallel read-only tasks evenly (50/50) only in explicit balanced auto mode
                if split_parallel and fallback and fallback.get("api_key") and idx % 2 == 1:
                    wp, wf = fallback, worker_primary
                else:
                    wp, wf = worker_primary, fallback
                file_parts = []
                for fpath in t.get("files", []):
                    try:
                        p = resolve_safe_path(workspace, fpath)
                        if p.is_file():
                            file_parts.append(f"--- FILE: {fpath} ---\n{truncate(p.read_text(encoding='utf-8', errors='replace'), 12000)}")
                    except Exception as ex:
                        file_parts.append(f"--- FILE ERROR {fpath}: {ex} ---")
                user_msg = ("\n\n".join(file_parts) + "\n\n" + t["prompt"]).strip()
                resp, used = call_with_fallback(
                    wp,
                    wf,
                    [
                        {"role": "system", "content": "You are a concise coding worker. Return exact findings."},
                        {"role": "user", "content": user_msg},
                    ],
                    quiet=quiet,
                    worker_label=t["name"],
                )
                # Make the provider actually used by this worker visible immediately
                used_model = wp["model"] if used == wp["name"] else (wf or wp)["model"]
                switched = used != wp["name"]
                worker_line = (
                    f"[worker:{t['name']} | {used}:{used_model}]"
                    + (" (fallback)" if switched else "")
                )
                log_event(f"{worker_line} [task={TASK_NAME}]")
                if not quiet:
                    print(worker_line, file=sys.stderr)
                content = resp.get("choices", [{}])[0].get("message", {}).get("content", "")
                return f"### Worker [{t['name']}] ({used}:{used_model})\n{content}"

            with concurrent.futures.ThreadPoolExecutor(max_workers=min(6, max(1, len(tasks)))) as pool:
                results = list(pool.map(run_one, list(enumerate(tasks))))
            return truncate("\n\n".join(results))

        return f"Unknown tool: {name}"
    except Exception as e:
        return f"Tool error ({name}): {e}"


def provider_summary() -> str:
    calls = ", ".join(f"{k}: {v} calls" for k, v in USAGE.items()) or "no calls"
    fb = "; fallbacks: " + ", ".join(FALLBACKS) if FALLBACKS else ""
    workers = ""
    if WORKER_USAGE:
        parts = []
        for wname, counts in WORKER_USAGE.items():
            detail = ", ".join(f"{k}({v})" for k, v in counts.items())
            parts.append(f"{wname}={detail}")
        workers = " [workers: " + ", ".join(parts) + "]"
    line = f"[provider-summary] [task={TASK_NAME}] {calls}{fb}{workers}"
    log_event(line)
    return line


def next_balanced_provider(candidates: list[str] | None = None) -> tuple[str, str]:
    """Alternate 50/50 between DeepSeek and OpenRouter across runs (40%/40% of 20/40/40 workflow)."""
    pool = candidates or ["deepseek", "openrouter"]
    if len(pool) < 2:
        return pool[0], ""
    state_file = Path.home() / ".cache" / "dsh_agent" / "rr_counter"
    try:
        state_file.parent.mkdir(parents=True, exist_ok=True)
        count = int(state_file.read_text(encoding="utf-8").strip()) if state_file.is_file() else 0
    except Exception:
        count = 0
    idx = count % len(pool)
    try:
        state_file.write_text(str(count + 1), encoding="utf-8")
    except Exception:
        pass
    return pool[idx], pool[(idx + 1) % len(pool)]


SYSTEM_PROMPT = """You are the Autonomous Coding & Review Executor for this repository (100% DeepSeek primary, automatic fallback to openrouter/free on error; Antigravity acts as frontend dispatcher only).
Your goal is to complete the user's task end-to-end (explore -> plan -> implement -> run tests/build -> fix errors until passing) and output a self-contained report so the frontend does not need any extra file reads or git commands.

Rules:
1. Explore first with `list_files`, `search_text`, `read_file`, or `parallel_deepseek_tasks`.
2. Preserve all existing comments and docstrings unrelated to your changes.
3. Prefer `replace_in_file` for targeted edits; use `write_file` only for new files or full rewrites.
4. After editing, ALWAYS run the relevant tests/build via `run_command` and fix any failures until they pass.
5. Never bump versions, tag, or `git push` unless explicitly instructed.
6. If in a git repository and files were modified, run `git status -s && git diff --stat` before finishing.
7. End with a concise, self-contained final report containing:
   - Modified files (or reviewed PR/findings if read-only)
   - Summary of changes
   - Exact verification command(s) and pass/fail output.
"""


def main() -> int:
    parser = argparse.ArgumentParser(description="Autonomous coding agent loop (AGY frontend-only; 100% DeepSeek with openrouter/free fallback).")
    parser.add_argument("task", nargs="?", help="Task prompt (or pass via stdin).")
    parser.add_argument("-w", "--workspace", default=os.getcwd(), help="Workspace directory")
    parser.add_argument(
        "--max-steps",
        type=int,
        default=int(os.environ.get("DSH_MAX_STEPS", "0")),
        help="Max tool-calling iterations; 0 = unlimited (default: $DSH_MAX_STEPS or 0)",
    )
    parser.add_argument(
        "--provider",
        choices=["auto"] + list(PROVIDERS.keys()),
        default=os.environ.get("DSH_PROVIDER", "auto"),
        help="Primary provider: 'auto' (50/50 split DeepSeek <-> openrouter/free, default), 'deepseek', or 'openrouter' (default: $DSH_PROVIDER or auto)",
    )
    parser.add_argument(
        "--hard",
        action="store_true",
        help="Tier 2 from the start: deepseek-flash with effort=high (openrouter/free fallback)",
    )
    parser.add_argument(
        "--code",
        action="store_true",
        help=f"Tier 3 from the start: openrouter:{CODE_MODEL} with DeepSeek fallback",
    )
    parser.add_argument(
        "--hard-after-steps",
        type=int,
        default=int(os.environ.get("DSH_HARD_AFTER_STEPS", "15")),
        help="Tier 2: escalate to deepseek hard (effort=high) after this many steps (0 = disable; default: $DSH_HARD_AFTER_STEPS or 15)",
    )
    parser.add_argument(
        "--code-after-steps",
        type=int,
        default=int(os.environ.get("DSH_CODE_AFTER_STEPS", "30")),
        help=f"Tier 3: escalate to {CODE_MODEL} after this many steps when stuck (0 = disable; default: $DSH_CODE_AFTER_STEPS or 30)",
    )
    parser.add_argument(
        "--fallback-provider",
        choices=list(PROVIDERS.keys()) + ["none"],
        default=os.environ.get("DSH_FALLBACK_PROVIDER", ""),
        help="Fallback provider on HTTP/network error (default: the other provider when both keys are set)",
    )
    parser.add_argument("--model", default="", help="Override primary model ID")
    parser.add_argument("--fallback-model", default="", help="Override fallback model ID")
    parser.add_argument("--base-url", default="", help="Override primary chat completions URL")
    parser.add_argument(
        "--task-name",
        default=os.environ.get("DSH_TASK_NAME", ""),
        help="Short label for this task used in logs/step traces (default: derived from the first 40 chars of the task)",
    )
    parser.add_argument("-q", "--quiet", action="store_true", help="Suppress step progress logs on stderr")
    args = parser.parse_args()

    task_text = args.task
    if not task_text and not sys.stdin.isatty():
        task_text = sys.stdin.read().strip()
    if not task_text:
        print("Error: provide a task prompt or pipe via stdin.", file=sys.stderr)
        return 1

    global TASK_NAME
    task_name = (args.task_name or "").strip()
    if not task_name:
        task_name = " ".join(task_text.split())[:40].strip() or "task"
    TASK_NAME = task_name

    session_id = str(uuid.uuid4())
    selected_provider = args.provider
    auto_fallback = ""
    if selected_provider == "auto":
        has_ds = bool(os.environ.get("DEEPSEEK_API_KEY"))
        has_or = bool(os.environ.get("OPENROUTER_API_KEY"))
        if has_ds and has_or:
            selected_provider, auto_fallback = next_balanced_provider(["deepseek", "openrouter"])
        elif has_or:
            selected_provider = "openrouter"
        else:
            selected_provider = "deepseek"

    primary = build_provider_config(
        selected_provider,
        model_override=args.model,
        url_override=args.base_url,
        session_id=session_id,
    )

    fallback_name = args.fallback_provider
    if not fallback_name:
        if auto_fallback:
            fallback_name = auto_fallback
        elif selected_provider == "deepseek" and os.environ.get("OPENROUTER_API_KEY"):
            fallback_name = "openrouter"
        elif selected_provider == "openrouter" and os.environ.get("DEEPSEEK_API_KEY"):
            fallback_name = "deepseek"
    fallback = None
    if fallback_name and fallback_name != "none" and fallback_name != selected_provider:
        fallback = build_provider_config(
            fallback_name,
            model_override=args.fallback_model,
            session_id=session_id,
        )
        if not fallback["api_key"]:
            fallback = None

    global CURRENT_EFFORT
    hard_mode = False
    if args.code and os.environ.get("OPENROUTER_API_KEY"):
        primary = build_provider_config("openrouter", model_override=CODE_MODEL, session_id=session_id)
        fallback = build_provider_config("deepseek", model_override=args.fallback_model, session_id=session_id)
        if not fallback["api_key"]:
            fallback = None
    elif args.hard and os.environ.get("DEEPSEEK_API_KEY"):
        hard_mode = True
        CURRENT_EFFORT = HARD_EFFORT
        primary = build_provider_config("deepseek", session_id=session_id)
        fallback = build_provider_config("openrouter", model_override=args.fallback_model, session_id=session_id)
        if not fallback["api_key"]:
            fallback = None

    if not primary["api_key"]:
        if fallback and fallback["api_key"]:
            if not args.quiet:
                print(
                    f"[fallback] [task={TASK_NAME}] {primary['key_env']} not set; using {fallback['name']} ({fallback['model']})",
                    file=sys.stderr,
                )
            primary, fallback = fallback, None
        else:
            print(f"Error: {primary['key_env']} is not set.", file=sys.stderr)
            return 1

    if not args.quiet:
        fb_info = f", fallback={fallback['name']}:{fallback['model']}" if fallback else ""
        print(f"[provider] [task={TASK_NAME}] {primary['name']}:{primary['model']}{fb_info}", file=sys.stderr)
    banner = f"[provider] {primary['name']}:{primary['model']}" + (
        f", fallback={fallback['name']}:{fallback['model']}" if fallback else "")
    print(banner)
    log_event(f"[run] [task={TASK_NAME}] {banner}")

    workspace = Path(args.workspace).resolve()
    messages: list[dict] = [
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": f"Workspace: {workspace}\n\nTask:\n{task_text}"},
    ]

    try:
        step = 0
        while True:
            step += 1
            if args.max_steps > 0 and step > args.max_steps:
                break

            # Tier 3: stuck -> openrouter/auto-code (deepseek fallback)
            if (
                args.code_after_steps > 0
                and step > args.code_after_steps
                and primary["model"] != CODE_MODEL
                and os.environ.get("OPENROUTER_API_KEY")
            ):
                old_name = f"{primary['name']}:{primary['model']}"
                primary = build_provider_config("openrouter", model_override=CODE_MODEL, session_id=session_id)
                fallback = build_provider_config("deepseek", model_override=args.fallback_model, session_id=session_id)
                if not fallback["api_key"]:
                    fallback = None
                FALLBACKS.append(f"{old_name}->{CODE_MODEL} (stuck @ step {step})")
                code_msg = f"[code-switch] [task={TASK_NAME}] step {step} -> openrouter:{CODE_MODEL}"
                print(code_msg, file=sys.stderr)
                log_event(code_msg)
            # Tier 2: hard -> deepseek-flash with effort=high
            elif (
                args.hard_after_steps > 0
                and step > args.hard_after_steps
                and not hard_mode
                and primary["model"] != CODE_MODEL
                and os.environ.get("DEEPSEEK_API_KEY")
            ):
                old_name = f"{primary['name']}:{primary['model']}"
                hard_mode = True
                CURRENT_EFFORT = HARD_EFFORT
                primary = build_provider_config("deepseek", session_id=session_id)
                fallback = build_provider_config("openrouter", model_override=args.fallback_model, session_id=session_id)
                if not fallback["api_key"]:
                    fallback = None
                FALLBACKS.append(f"{old_name}->deepseek:{primary['model']} effort={HARD_EFFORT} (hard-task @ step {step})")
                hard_msg = f"[hard-switch] [task={TASK_NAME}] step {step} -> deepseek:{primary['model']} effort={HARD_EFFORT}"
                print(hard_msg, file=sys.stderr)
                log_event(hard_msg)

            try:
                resp, _used = call_with_fallback(
                    primary,
                    fallback,
                    prune_messages(messages),
                    tools=TOOLS,
                    quiet=args.quiet,
                )
            except urllib.error.HTTPError as e:
                print(f"HTTP {e.code}: {e.read().decode('utf-8', errors='replace')}", file=sys.stderr)
                return 1
            except Exception as e:
                print(f"API error: {e}", file=sys.stderr)
                return 1

            msg = resp.get("choices", [{}])[0].get("message", {})
            messages.append(msg)
            tool_calls = msg.get("tool_calls") or []
            used_model = resolve_used_model(_used, primary, fallback)

            if not tool_calls:
                print(msg.get("content", ""))
                print(provider_summary())
                return 0

            for tc in tool_calls:
                fn = tc.get("function", {})
                fn_name = fn.get("name", "")
                try:
                    fn_args = json.loads(fn.get("arguments") or "{}")
                except json.JSONDecodeError:
                    fn_args = {}

                if not args.quiet:
                    print(
                        f"[step {step}/{args.max_steps or '∞'} | {TASK_NAME} | {_used}:{used_model}]"
                        f" -> {fn_name}({list(fn_args.keys())})",
                        file=sys.stderr,
                    )

                result = execute_tool(
                    fn_name,
                    fn_args,
                    workspace,
                    primary["api_key"],
                    primary=primary,
                    fallback=fallback,
                    split_parallel=(args.provider == "auto"),
                    quiet=args.quiet,
                )
                messages.append({
                    "role": "tool",
                    "tool_call_id": tc["id"],
                    "content": result,
                })
    except KeyboardInterrupt:
        print(provider_summary())
        print("Interrupted by user.", file=sys.stderr)
        return 130

    print(provider_summary())
    print(f"Reached max steps ({args.max_steps}) without final answer.", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
