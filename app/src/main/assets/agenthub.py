#!/usr/bin/env python3
"""agenthub: lets the SSH Client phone app watch coding agents on this host.

Claude Code calls `agenthub.py hook` for the events registered by
`agenthub.py install`. Each call records what the session is doing in
~/.agenthub/sessions/<session id>.json. The phone reads that with
`agenthub.py status` over SSH and can answer a waiting permission request
or question with `agenthub.py answer`.

A hook only ever waits for the phone while the phone is actually looking
(it polled within the last WATCH_WINDOW seconds). Otherwise it returns at
once and Claude Code asks in its own window as usual.

Standard library only. Works on Python 3.6+.
"""
import json
import os
import re
import subprocess
import sys
import time
import uuid

VERSION = 3

HOME = os.path.expanduser("~")
ROOT = os.path.join(HOME, ".agenthub")
SESSIONS = os.path.join(ROOT, "sessions")
REQUESTS = os.path.join(ROOT, "requests")
ANSWERS = os.path.join(ROOT, "answers")
WATCHER = os.path.join(ROOT, "watcher")
SETTINGS = os.path.join(HOME, ".claude", "settings.json")

WATCH_WINDOW = 20        # seconds a poll from the phone counts as "watching"
MAX_WAIT = 280           # longest a hook waits for an answer
HOOK_TIMEOUT = 320       # timeout registered for the hooks that may wait
ENDED_KEEP = 6 * 3600    # ended sessions are listed this long
STALE_AFTER = 3 * 86400  # sessions untouched this long are dropped

SAFE_ID = re.compile(r"^[A-Za-z0-9._-]{1,128}$")
MARKER = ".agenthub/agenthub.py"
SHELLS = ("sh", "bash", "dash", "zsh", "fish", "ksh", "tmux", "screen", "sshd", "login", "su", "sudo")

EVENTS_PLAIN = ["SessionStart", "UserPromptSubmit", "PostToolUse", "Notification",
                "Stop", "SessionEnd", "TaskCreated", "TaskCompleted"]
EVENTS_WAITING = ["PreToolUse", "PermissionRequest"]


# ── small helpers ────────────────────────────────────────────────────

def now():
    return int(time.time())


def ensure_dirs():
    for d in (ROOT, SESSIONS, REQUESTS, ANSWERS):
        if not os.path.isdir(d):
            os.makedirs(d, exist_ok=True)
            try:
                os.chmod(d, 0o700)
            except OSError:
                pass


def read_json(path, default=None):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_json(path, data):
    tmp = "%s.%d.%s.tmp" % (path, os.getpid(), uuid.uuid4().hex[:6])
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, path)


def remove(path):
    try:
        os.remove(path)
    except OSError:
        pass


def clip(text, limit):
    text = "" if text is None else str(text)
    return text if len(text) <= limit else text[: limit - 1] + "…"


def one_line(text, limit=140):
    text = "" if text is None else str(text)
    for line in text.splitlines():
        if line.strip():
            return clip(line.strip(), limit)
    return ""


class Locked(object):
    """Serialises updates to one session file across concurrent hook calls."""

    def __init__(self, sid):
        self.path = os.path.join(SESSIONS, sid + ".lock")
        self.fh = None

    def __enter__(self):
        try:
            import fcntl
            self.fh = open(self.path, "w")
            fcntl.flock(self.fh, fcntl.LOCK_EX)
        except Exception:
            self.fh = None
        return self

    def __exit__(self, *exc):
        if self.fh is not None:
            try:
                import fcntl
                fcntl.flock(self.fh, fcntl.LOCK_UN)
                self.fh.close()
            except Exception:
                pass
        return False


def session_path(sid):
    return os.path.join(SESSIONS, sid + ".json")


def update_session(sid, fn):
    with Locked(sid):
        s = read_json(session_path(sid)) or {"id": sid, "started": now(), "status": "idle",
                                               "title": "", "cwd": "", "activity": "",
                                               "todos": [], "tmux": "", "pending": None}
        fn(s)
        s["updated"] = now()
        write_json(session_path(sid), s)
        return s


def watching():
    try:
        return time.time() - os.path.getmtime(WATCHER) <= WATCH_WINDOW
    except OSError:
        return False


def tmux_session():
    """Name of the tmux session this agent runs in, or ''."""
    pane = os.environ.get("TMUX_PANE")
    if not os.environ.get("TMUX") or not pane:
        return ""
    try:
        out = subprocess.run(["tmux", "display-message", "-p", "-t", pane, "#S"],
                             stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=2)
        return out.stdout.decode("utf-8", "replace").strip()
    except Exception:
        return ""


def agent_pid():
    """PID of the agent process that ran this hook, when it can be told."""
    try:
        pid = os.getppid()
        for _ in range(6):
            with open("/proc/%d/cmdline" % pid, "rb") as f:
                argv = [a.decode("utf-8", "replace") for a in f.read().split(b"\0") if a]
            prog = os.path.basename(argv[0]) if argv else ""
            cmd = " ".join(argv)
            # The agent itself, never a shell that merely wraps the hook or
            # happens to have "claude" somewhere in a path.
            if prog not in SHELLS and "agenthub" not in cmd and (prog == "claude" or "claude" in cmd):
                return pid
            with open("/proc/%d/stat" % pid, "r") as f:
                pid = int(f.read().rsplit(")", 1)[1].split()[1])
            if pid <= 1:
                break
    except Exception:
        pass
    return 0


# ── where an agent can be reached ────────────────────────────────────

def proc_parent(pid):
    """(name, parent pid) of a process, or ('', 0)."""
    try:
        with open("/proc/%d/stat" % pid, "r") as f:
            raw = f.read()
        name = raw[raw.index("(") + 1:raw.rindex(")")]
        return name, int(raw.rsplit(")", 1)[1].split()[1])
    except Exception:
        return "", 0


def ancestors(pid):
    out = []
    for _ in range(40):
        _, pid = proc_parent(pid)
        if pid <= 1:
            break
        out.append(pid)
    return out


def connection_pid():
    """The sshd process serving the SSH connection this command came over.

    A terminal opened over the same connection is a child of that same
    process, so an agent started in that terminal has it as an ancestor.
    """
    pid = os.getpid()
    for _ in range(40):
        _, pid = proc_parent(pid)
        if pid <= 1:
            return 0
        if proc_parent(pid)[0].startswith("sshd"):
            return pid
    return 0


PANE = re.compile(r"^%[0-9]{1,6}$")


def tmux_panes():
    try:
        out = subprocess.run(["tmux", "list-panes", "-a", "-F", "#{pane_id}"],
                             stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=3)
        return set(out.stdout.decode("utf-8", "replace").split())
    except Exception:
        return set()


def reach_of(s, conn, panes):
    """How a message can get to this agent: 'tmux', 'here' (the terminal of
    the connection asking), or '' (some other terminal: out of reach)."""
    pane = str(s.get("pane") or "")
    if pane:
        return "tmux" if PANE.match(pane) and pane in panes() else ""
    pid = int(s.get("pid") or 0)
    if conn and pid and conn in ancestors(pid):
        return "here"
    return ""


# ── the agent's conversation, from Claude Code's own session file ────

TAIL_BYTES = 600 * 1024


def find_transcript(s):
    path = str(s.get("transcript") or "")
    if path and os.path.isfile(path):
        return path
    sid = str(s.get("id") or "")
    base = os.path.join(HOME, ".claude", "projects")
    try:
        for d in os.listdir(base):
            cand = os.path.join(base, d, sid + ".jsonl")
            if os.path.isfile(cand):
                return cand
    except OSError:
        pass
    return ""


def conversation(path, limit):
    """The last [limit] things said in a session: what the owner asked,
    what the agent answered, and one line per tool it used."""
    items = []
    try:
        size = os.path.getsize(path)
        with open(path, "rb") as f:
            if size > TAIL_BYTES:
                f.seek(size - TAIL_BYTES)
                f.readline()                    # drop the line the cut landed in
            raw = f.read().decode("utf-8", "replace")
    except OSError:
        return items
    for n, line in enumerate(raw.splitlines()):
        try:
            rec = json.loads(line)
        except ValueError:
            continue
        if not isinstance(rec, dict) or rec.get("isSidechain") or rec.get("isMeta"):
            continue
        kind = rec.get("type")
        if kind not in ("user", "assistant"):
            continue
        msg = rec.get("message") or {}
        content = msg.get("content")
        key = str(rec.get("uuid") or n)[:12]
        blocks = content if isinstance(content, list) else [{"type": "text", "text": content}]
        for i, b in enumerate(blocks):
            if not isinstance(b, dict):
                continue
            t = b.get("type")
            if t == "text":
                text = str(b.get("text") or "").strip()
                if not text:
                    continue
                # Output of local commands and other bookkeeping, not conversation.
                if kind == "user" and text.startswith("<") and ("command" in text[:40] or "system" in text[:40]):
                    continue
                items.append({"k": "%s-%d" % (key, i), "role": "you" if kind == "user" else "agent",
                              "text": clip(text, 6000)})
            elif t == "tool_use" and kind == "assistant":
                try:
                    what = describe(str(b.get("name") or ""), b.get("input"))
                except Exception:
                    what = str(b.get("name") or "tool")
                items.append({"k": "%s-%d" % (key, i), "role": "tool", "text": clip(what, 300)})
    return items[-limit:]


# ── describing what a tool call does ─────────────────────────────────

def describe(tool, inp):
    inp = inp if isinstance(inp, dict) else {}
    if tool == "Bash":
        return "Run: " + one_line(inp.get("command"), 120)
    if tool in ("Edit", "MultiEdit", "Write", "NotebookEdit"):
        return ("Write " if tool == "Write" else "Edit ") + short_path(inp.get("file_path") or inp.get("notebook_path"))
    if tool == "Read":
        return "Read " + short_path(inp.get("file_path"))
    if tool in ("Grep", "Glob"):
        return "Search: " + clip(inp.get("pattern"), 80)
    if tool == "WebFetch":
        return "Fetch " + clip(inp.get("url"), 100)
    if tool == "WebSearch":
        return "Web search: " + clip(inp.get("query"), 80)
    if tool in ("Task", "Agent"):
        return "Sub-agent: " + clip(inp.get("description") or inp.get("prompt"), 80)
    if tool == "AskUserQuestion":
        return "Asking you a question"
    if tool in ("TodoWrite", "TaskCreate", "TaskUpdate", "TaskList", "TaskGet"):
        return "Updating its task list"
    return str(tool or "Working")


def short_path(p):
    p = str(p or "")
    parts = p.replace("\\", "/").split("/")
    return "/".join(parts[-2:]) if len(parts) > 2 else p


def permission_detail(tool, inp):
    inp = inp if isinstance(inp, dict) else {}
    if tool == "Bash":
        d = str(inp.get("command") or "")
        if inp.get("description"):
            d += "\n\n" + str(inp.get("description"))
        return clip(d, 2000)
    for key in ("file_path", "notebook_path", "url", "query", "pattern"):
        if inp.get(key):
            return clip(inp.get(key), 500)
    try:
        return clip(json.dumps(inp, ensure_ascii=False), 800)
    except Exception:
        return ""


# ── to-do list bookkeeping ───────────────────────────────────────────

def apply_todowrite(s, inp):
    todos = []
    for t in (inp or {}).get("todos") or []:
        if not isinstance(t, dict):
            continue
        state = str(t.get("status") or "pending")
        text = t.get("activeForm") if state == "in_progress" and t.get("activeForm") else t.get("content")
        todos.append({"id": str(t.get("id") or len(todos)), "text": clip(text, 160), "state": state})
    s["todos"] = todos


def apply_task_update(s, inp):
    inp = inp if isinstance(inp, dict) else {}
    tid = str(inp.get("taskId") or inp.get("task_id") or inp.get("id") or "")
    status = inp.get("status")
    if not tid or not status:
        return
    for t in s.get("todos") or []:
        if t.get("id") == tid:
            t["state"] = "completed" if status in ("completed", "done") else str(status)
            if inp.get("subject"):
                t["text"] = clip(inp.get("subject"), 160)


# ── waiting for the phone ────────────────────────────────────────────

def wait_for_answer(rid):
    """Blocks until the phone answers, stops watching, or MAX_WAIT passes."""
    path = os.path.join(ANSWERS, rid + ".json")
    request = os.path.join(REQUESTS, rid + ".json")
    deadline = time.time() + MAX_WAIT
    while time.time() < deadline:
        ans = read_json(path)
        if ans is not None:
            remove(path)
            return ans
        if not watching() or not os.path.exists(request):
            return None      # the phone left, or the request was superseded
        time.sleep(0.25)
    return None


def request_live(rid):
    """True while a hook is still blocked waiting on this request."""
    req = read_json(os.path.join(REQUESTS, str(rid) + ".json")) if rid else None
    if not req or not req.get("waiting"):
        return False
    pid = int(req.get("pid") or 0)
    return os.path.exists("/proc/%d" % pid) if (pid and os.path.isdir("/proc")) else True


def open_request(sid, kind, tool, summary, detail, questions, answerable):
    rid = uuid.uuid4().hex[:16]
    req = {"id": rid, "session": sid, "kind": kind, "tool": tool, "summary": summary,
           "detail": detail, "questions": questions, "waiting": bool(answerable),
           "created": now(), "pid": os.getpid()}
    write_json(os.path.join(REQUESTS, rid + ".json"), req)
    return req


def close_request(rid):
    remove(os.path.join(REQUESTS, rid + ".json"))
    remove(os.path.join(ANSWERS, rid + ".json"))


def clear_pending(s):
    p = s.get("pending")
    if p and p.get("id"):
        close_request(p["id"])
    s["pending"] = None


# ── the hook ─────────────────────────────────────────────────────────

def hook():
    try:
        data = json.load(sys.stdin)
    except ValueError:
        return 0
    if not isinstance(data, dict):
        return 0
    sid = str(data.get("session_id") or "")
    if not SAFE_ID.match(sid):
        return 0
    ensure_dirs()
    event = data.get("hook_event_name") or ""
    tool = data.get("tool_name") or ""
    inp = data.get("tool_input")
    cwd = data.get("cwd") or ""

    transcript = str(data.get("transcript_path") or "")

    def base(s):
        if cwd:
            s["cwd"] = cwd
        if not s.get("tmux"):
            s["tmux"] = tmux_session()
        if not s.get("pane") and os.environ.get("TMUX"):
            s["pane"] = os.environ.get("TMUX_PANE") or ""
        if transcript:
            s["transcript"] = transcript
        if not s.get("pid"):
            s["pid"] = agent_pid()

    if event == "SessionStart":
        def f(s):
            base(s)
            s["status"] = "idle"
            s["activity"] = "Waiting for a prompt"
            s.pop("ended", None)
        update_session(sid, f)

    elif event == "UserPromptSubmit":
        prompt = data.get("prompt") or ""

        def f(s):
            base(s)
            clear_pending(s)
            if not s.get("title"):
                s["title"] = one_line(prompt, 60)
            s["status"] = "working"
            s["activity"] = "Thinking"
            s.pop("ended", None)
        update_session(sid, f)

    elif event == "PreToolUse":
        if tool == "AskUserQuestion":
            return ask_question(sid, inp, base)

        def f(s):
            base(s)
            if tool == "TodoWrite":
                apply_todowrite(s, inp)
            elif tool == "TaskUpdate":
                apply_task_update(s, inp)
            p = s.get("pending")
            if p and request_live(p.get("id")):
                return       # another call of this agent is still waiting on the owner
            # A new tool call means whatever was pending before got settled.
            clear_pending(s)
            s["status"] = "working"
            s["activity"] = describe(tool, inp)
        update_session(sid, f)

    elif event == "PostToolUse":
        def f(s):
            base(s)
            clear_pending(s)
            if s.get("status") in ("needs_permission", "needs_answer"):
                s["status"] = "working"
        update_session(sid, f)

    elif event == "PermissionRequest":
        return permission(sid, tool, inp, base)

    elif event == "Notification":
        kind = data.get("notification_type") or ""
        message = one_line(data.get("message"), 160)

        def f(s):
            base(s)
            if kind == "permission_prompt":
                if not s.get("pending"):
                    s["status"] = "needs_permission"
                    s["activity"] = message or "Needs your permission"
            elif kind in ("idle_prompt", "agent_completed"):
                if not s.get("pending"):
                    s["status"] = "idle"
                    s["activity"] = "Waiting for your next message"
            elif kind in ("elicitation_dialog", "agent_needs_input"):
                if not s.get("pending"):
                    s["status"] = "needs_answer"
                    s["activity"] = message or "Needs your answer"
        update_session(sid, f)

    elif event == "TaskCreated":
        tid = str(data.get("task_id") or "")
        subject = data.get("task_subject") or ""

        def f(s):
            base(s)
            todos = s.get("todos") or []
            if tid and not any(t.get("id") == tid for t in todos):
                todos.append({"id": tid, "text": clip(subject, 160), "state": "pending"})
            s["todos"] = todos
        update_session(sid, f)

    elif event == "TaskCompleted":
        tid = str(data.get("task_id") or "")

        def f(s):
            base(s)
            for t in s.get("todos") or []:
                if t.get("id") == tid:
                    t["state"] = "completed"
        update_session(sid, f)

    elif event == "Stop":
        def f(s):
            base(s)
            clear_pending(s)
            s["status"] = "idle"
            s["activity"] = "Finished its turn, waiting for you"
        update_session(sid, f)

    elif event == "SessionEnd":
        def f(s):
            clear_pending(s)
            s["status"] = "ended"
            s["activity"] = "Session closed"
            s["ended"] = now()
        update_session(sid, f)

    return 0


def permission(sid, tool, inp, base):
    answerable = watching()
    req = open_request(sid, "permission", tool, describe(tool, inp), permission_detail(tool, inp), [], answerable)

    def f(s):
        base(s)
        clear_pending(s)
        s["status"] = "needs_permission"
        s["activity"] = describe(tool, inp)
        s["pending"] = {"id": req["id"]}
    update_session(sid, f)

    if not answerable:
        return 0  # nobody is looking at the phone: Claude Code asks in its own window

    ans = wait_for_answer(req["id"])
    decision = (ans or {}).get("decision")

    def done(s):
        p = s.get("pending") or {}
        if p.get("id") == req["id"]:
            if decision in ("allow", "deny"):
                close_request(req["id"])
                s["pending"] = None
                s["status"] = "working"
                s["activity"] = ("Allowed: " if decision == "allow" else "Denied: ") + describe(tool, inp)
            else:
                mark_not_waiting(req["id"])
    update_session(sid, done)

    if decision == "allow":
        emit({"hookSpecificOutput": {"hookEventName": "PermissionRequest",
                                     "decision": {"behavior": "allow"}}})
    elif decision == "deny":
        emit({"hookSpecificOutput": {"hookEventName": "PermissionRequest",
                                     "decision": {"behavior": "deny",
                                                  "message": "Denied by the owner from their phone."}}})
    return 0


def ask_question(sid, inp, base):
    inp = inp if isinstance(inp, dict) else {}
    raw = inp.get("questions") or []
    questions = []
    for q in raw:
        if not isinstance(q, dict):
            continue
        questions.append({
            "header": clip(q.get("header"), 40),
            "question": clip(q.get("question"), 400),
            "multi": bool(q.get("multiSelect")),
            "options": [{"label": clip(o.get("label"), 120), "description": clip(o.get("description"), 240)}
                        for o in (q.get("options") or []) if isinstance(o, dict)],
        })
    answerable = watching() and bool(questions)
    summary = questions[0]["question"] if questions else "Has a question for you"
    req = open_request(sid, "question", "AskUserQuestion", summary, "", questions, answerable)

    def f(s):
        base(s)
        clear_pending(s)
        s["status"] = "needs_answer"
        s["activity"] = "Asks: " + one_line(summary, 120)
        s["pending"] = {"id": req["id"]}
    update_session(sid, f)

    if not answerable:
        return 0

    ans = wait_for_answer(req["id"])
    choices = (ans or {}).get("choices") if (ans or {}).get("decision") == "choose" else None
    answers = {}
    if isinstance(choices, list):
        for q, picked in zip(raw, choices):
            if not isinstance(q, dict) or not isinstance(picked, list) or not picked:
                continue
            allowed = [o.get("label") for o in (q.get("options") or []) if isinstance(o, dict)]
            # Only labels the agent actually offered are passed back.
            good = [p for p in picked if p in allowed]
            if good:
                answers[str(q.get("question"))] = ", ".join(str(g) for g in good)

    answered = bool(answers) and len(answers) == len([q for q in raw if isinstance(q, dict)])

    def done(s):
        p = s.get("pending") or {}
        if p.get("id") == req["id"]:
            if answered:
                close_request(req["id"])
                s["pending"] = None
                s["status"] = "working"
                s["activity"] = "Answered: " + clip(", ".join(answers.values()), 100)
            else:
                mark_not_waiting(req["id"])
    update_session(sid, done)

    if answered:
        updated = dict(inp)
        updated["answers"] = answers
        emit({"hookSpecificOutput": {"hookEventName": "PreToolUse",
                                     "permissionDecision": "allow",
                                     "permissionDecisionReason": "Answered by the owner from their phone.",
                                     "updatedInput": updated}})
    return 0


def mark_not_waiting(rid):
    path = os.path.join(REQUESTS, rid + ".json")
    req = read_json(path)
    if req:
        req["waiting"] = False
        write_json(path, req)


def emit(obj):
    sys.stdout.write(json.dumps(obj))
    sys.stdout.flush()


# ── commands for the phone ───────────────────────────────────────────

def pid_alive(pid):
    if not pid:
        return True
    return os.path.exists("/proc/%d" % pid) if os.path.isdir("/proc") else True


def hooks_registered():
    cfg = read_json(SETTINGS) or {}
    for entries in (cfg.get("hooks") or {}).values():
        for entry in entries if isinstance(entries, list) else []:
            for h in (entry or {}).get("hooks") or []:
                if MARKER in str((h or {}).get("command") or ""):
                    return True
    return False


def have_tmux():
    for d in os.environ.get("PATH", "").split(os.pathsep) + ["/usr/bin", "/usr/local/bin", "/bin"]:
        if d and os.path.exists(os.path.join(d, "tmux")):
            return True
    return False


def status(watch):
    ensure_dirs()
    if watch:
        with open(WATCHER, "w") as f:
            f.write(str(now()))
    t = now()
    out = []
    conn = connection_pid()
    pane_cache = []

    def panes():
        if not pane_cache:
            pane_cache.append(tmux_panes())
        return pane_cache[0]

    for name in sorted(os.listdir(SESSIONS)):
        if not name.endswith(".json"):
            continue
        s = read_json(os.path.join(SESSIONS, name))
        if not isinstance(s, dict) or not SAFE_ID.match(str(s.get("id") or "")):
            continue
        sid = s["id"]
        updated = int(s.get("updated") or 0)
        ended = s.get("status") == "ended"
        # The agent process is gone without saying goodbye (killed, host rebooted).
        if not ended and not pid_alive(int(s.get("pid") or 0)):
            ended = True
            s["status"] = "ended"
            s["activity"] = "Session closed"
            s.setdefault("ended", updated)
        if (ended and t - int(s.get("ended") or updated) > ENDED_KEEP) or t - updated > STALE_AFTER:
            drop_session(sid)
            continue

        pending = None
        p = s.get("pending")
        if p and p.get("id") and not ended:
            req = read_json(os.path.join(REQUESTS, p["id"] + ".json"))
            if req:
                answerable = bool(req.get("waiting")) and os.path.exists("/proc/%d" % int(req.get("pid") or 0)) \
                    if os.path.isdir("/proc") else bool(req.get("waiting"))
                pending = {"id": req["id"], "kind": req.get("kind") or "permission",
                           "tool": req.get("tool") or "", "summary": req.get("summary") or "",
                           "detail": req.get("detail") or "", "questions": req.get("questions") or [],
                           "answerable": answerable, "created": int(req.get("created") or 0)}

        todos = [{"text": str(x.get("text") or ""), "state": str(x.get("state") or "pending")}
                 for x in (s.get("todos") or []) if isinstance(x, dict)]
        cwd = str(s.get("cwd") or "")
        title = s.get("title") or (os.path.basename(cwd.rstrip("/")) if cwd else "") or "Agent"
        out.append({
            "id": sid, "title": title, "cwd": cwd, "status": s.get("status") or "idle",
            "activity": s.get("activity") or "", "todos": todos,
            "done": len([x for x in todos if x["state"] == "completed"]), "total": len(todos),
            "updated": updated, "started": int(s.get("started") or updated),
            "tmux": s.get("tmux") or "", "pending": pending,
            "reach": "" if ended else reach_of(s, conn, panes),
        })

    rank = {"needs_permission": 0, "needs_answer": 0, "working": 1, "idle": 2, "ended": 3}
    out.sort(key=lambda x: (rank.get(x["status"], 2), -x["updated"]))
    emit({"version": VERSION, "hooks": hooks_registered(), "tmux": have_tmux(), "now": t, "sessions": out})
    return 0


def drop_session(sid):
    s = read_json(session_path(sid)) or {}
    p = s.get("pending") or {}
    if p.get("id"):
        close_request(p["id"])
    remove(session_path(sid))
    remove(os.path.join(SESSIONS, sid + ".lock"))


def answer(args):
    if len(args) < 2 or not SAFE_ID.match(args[0]):
        sys.stderr.write("usage: answer <request id> allow|deny|pass|choose <hex json>\n")
        return 2
    rid, decision = args[0], args[1]
    if not os.path.exists(os.path.join(REQUESTS, rid + ".json")):
        sys.stderr.write("That request is no longer waiting.\n")
        return 1
    ensure_dirs()
    if decision in ("allow", "deny", "pass"):
        write_json(os.path.join(ANSWERS, rid + ".json"), {"decision": decision})
        return 0
    if decision == "choose" and len(args) >= 3:
        try:
            choices = json.loads(bytes.fromhex(args[2]).decode("utf-8"))
        except ValueError:
            sys.stderr.write("Unreadable answer.\n")
            return 2
        write_json(os.path.join(ANSWERS, rid + ".json"), {"decision": "choose", "choices": choices})
        return 0
    sys.stderr.write("Unknown decision.\n")
    return 2


def dismiss(args):
    if not args or not SAFE_ID.match(args[0]):
        return 2
    drop_session(args[0])
    return 0


def show(args):
    """Prints the recent conversation of one agent as JSON."""
    if not args or not SAFE_ID.match(args[0]):
        return 2
    limit = 80
    if len(args) > 1 and args[1].isdigit():
        limit = max(1, min(300, int(args[1])))
    s = read_json(session_path(args[0]))
    if not isinstance(s, dict):
        emit({"id": args[0], "found": False, "items": []})
        return 0
    s["id"] = args[0]
    path = find_transcript(s)
    emit({"id": args[0], "found": bool(path), "items": conversation(path, limit) if path else []})
    return 0


def agent_pane(sid):
    s = read_json(session_path(sid))
    pane = str((s or {}).get("pane") or "")
    if not PANE.match(pane) or pane not in tmux_panes():
        sys.stderr.write("That agent is not in a tmux window any more.\n")
        return ""
    if not pid_alive(int((s or {}).get("pid") or 0)):
        sys.stderr.write("That agent has ended.\n")
        return ""
    return pane


def send(args):
    """Types a message into the agent's tmux window and presses Enter."""
    if len(args) < 2 or not SAFE_ID.match(args[0]):
        sys.stderr.write("usage: send <session id> <hex text>\n")
        return 2
    try:
        text = bytes.fromhex(args[1]).decode("utf-8")
    except ValueError:
        sys.stderr.write("Unreadable message.\n")
        return 2
    # One line: a line break would be taken as Enter half-way through.
    text = " ".join(text.split())
    if not text:
        return 2
    pane = agent_pane(args[0])
    if not pane:
        return 1
    r = subprocess.run(["tmux", "send-keys", "-t", pane, "-l", "--", text],
                       stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, timeout=5)
    if r.returncode != 0:
        sys.stderr.write(r.stderr.decode("utf-8", "replace").strip() + "\n")
        return 1
    time.sleep(0.3)        # let the agent take the text in before the Enter
    subprocess.run(["tmux", "send-keys", "-t", pane, "Enter"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5)
    return 0


KEYS = {"esc": "Escape", "enter": "Enter"}


def press(args):
    """Presses one named key in the agent's tmux window (esc interrupts it)."""
    if len(args) < 2 or not SAFE_ID.match(args[0]) or args[1] not in KEYS:
        sys.stderr.write("usage: key <session id> esc|enter\n")
        return 2
    pane = agent_pane(args[0])
    if not pane:
        return 1
    subprocess.run(["tmux", "send-keys", "-t", pane, KEYS[args[1]]],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5)
    return 0


# ── install / uninstall ──────────────────────────────────────────────

def hook_command():
    return 'python3 "%s" hook' % os.path.abspath(__file__)


def strip_ours(cfg):
    hooks = cfg.get("hooks")
    if not isinstance(hooks, dict):
        return
    for event in list(hooks.keys()):
        entries = hooks.get(event)
        if not isinstance(entries, list):
            continue
        kept = []
        for entry in entries:
            if not isinstance(entry, dict):
                kept.append(entry)
                continue
            inner = [h for h in (entry.get("hooks") or [])
                     if MARKER not in str((h or {}).get("command") or "")]
            if inner:
                entry = dict(entry)
                entry["hooks"] = inner
                kept.append(entry)
        if kept:
            hooks[event] = kept
        else:
            del hooks[event]
    if not hooks:
        cfg.pop("hooks", None)


def load_settings():
    if not os.path.exists(SETTINGS):
        return {}, False
    with open(SETTINGS, "r", encoding="utf-8") as f:
        text = f.read()
    if not text.strip():
        return {}, True
    cfg = json.loads(text)   # an unreadable file is left alone: the error stops us
    if not isinstance(cfg, dict):
        raise ValueError("settings.json is not a JSON object")
    return cfg, True


def save_settings(cfg, existed):
    os.makedirs(os.path.dirname(SETTINGS), exist_ok=True)
    if existed:
        backup = SETTINGS + ".agenthub-backup"
        if not os.path.exists(backup):
            with open(SETTINGS, "rb") as src, open(backup, "wb") as dst:
                dst.write(src.read())
    tmp = SETTINGS + ".agenthub-tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2, ensure_ascii=False)
        f.write("\n")
    os.replace(tmp, SETTINGS)


def install():
    ensure_dirs()
    try:
        cfg, existed = load_settings()
    except ValueError as e:
        sys.stderr.write("Could not read %s (%s). Nothing was changed.\n" % (SETTINGS, e))
        return 1
    strip_ours(cfg)
    hooks = cfg.setdefault("hooks", {})
    cmd = hook_command()
    for event in EVENTS_PLAIN:
        hooks.setdefault(event, []).append({"hooks": [{"type": "command", "command": cmd, "timeout": 15}]})
    for event in EVENTS_WAITING:
        hooks.setdefault(event, []).append(
            {"matcher": "", "hooks": [{"type": "command", "command": cmd, "timeout": HOOK_TIMEOUT}]})
    save_settings(cfg, existed)
    print("Agent monitoring is set up. New Claude Code sessions on this host will appear in the app.")
    return 0


def uninstall():
    try:
        cfg, existed = load_settings()
    except ValueError as e:
        sys.stderr.write("Could not read %s (%s). Nothing was changed.\n" % (SETTINGS, e))
        return 1
    if existed:
        strip_ours(cfg)
        save_settings(cfg, existed)
    print("Agent monitoring was removed from Claude Code's settings.")
    return 0


def main(argv):
    cmd = argv[1] if len(argv) > 1 else ""
    if cmd == "hook":
        try:
            return hook()
        except Exception:
            return 0      # a monitoring problem must never get in the agent's way
    if cmd == "status":
        return status("--watch" in argv[2:])
    if cmd == "answer":
        return answer(argv[2:])
    if cmd == "dismiss":
        return dismiss(argv[2:])
    if cmd == "show":
        return show(argv[2:])
    if cmd == "send":
        return send(argv[2:])
    if cmd == "key":
        return press(argv[2:])
    if cmd == "unwatch":
        remove(WATCHER)      # the owner is now looking at the agent directly
        return 0
    if cmd == "install":
        return install()
    if cmd == "uninstall":
        return uninstall()
    if cmd == "version":
        print(VERSION)
        return 0
    sys.stderr.write("usage: agenthub.py hook|status [--watch]|unwatch|answer|dismiss|show|send|key|install|uninstall|version\n")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
