# Pocket SSH

An SSH client for Android phones, built to be the one place you manage your
servers from: a terminal that behaves on a touch screen, plus files, tunnels,
logs, server health and your coding agents, per host.

It is a personal project. There are no releases; you build it yourself.

<p>
  <img src="docs/screenshots/home.png" width="19%" alt="Host list: a connected host with load, memory and disk, two pinned commands, and shortcuts to terminal, files, tunnels, health, logs and agents">
  <img src="docs/screenshots/terminal.png" width="19%" alt="Terminal with command suggestions and the extra key row">
  <img src="docs/screenshots/agents.png" width="19%" alt="Agents: a Claude Code session waiting for an answer, with the choices to pick from">
  <img src="docs/screenshots/logs.png" width="19%" alt="Log viewer following a file, with warnings and errors coloured">
  <img src="docs/screenshots/files.png" width="19%" alt="File browser on a host">
</p>

The screenshots show a test server with made-up hosts and files.

## What it does

**Terminal**

- Smooth scrolling and fling, with scrollback.
- Long-press to select, with drag handles, Copy and Paste.
- Links open or copy in full, even when a long address runs over several rows.
- An extra key row (Esc, Tab, Ctrl, Alt, arrows and more) above the keyboard.
- Command suggestions above the keyboard: program names, sub-commands and
  options, and your own past commands on that host.
- Optional AI suggestions from Claude, with your own Anthropic API key
  (see [AI suggestions](#ai-suggestions)).

**Sessions**

- Sessions stay connected when you leave the app, and reconnect by themselves
  after a network change.
- Password, key file, or keys generated and kept in the app (Ed25519, RSA).
- A key kept in the app can be exported to a file for use in another app,
  after you confirm with your fingerprint or screen lock.
- Host keys are checked on every connection; a changed key stops the login.
- Jump hosts.

**Per host**

- Files: browse, upload, download, rename, change permissions (SFTP).
- Tunnels: local, remote and SOCKS forwards.
- Health: load, memory and disk on the host's card, and a fuller screen.
- Logs: follow a file, a systemd service or any command, with search and pause.
- Actions: pin your own commands to a host and run them with one tap.
- Agents: see the Claude Code sessions running on a host, read their
  conversation, answer permission requests and questions, and write to them
  (see [Agents](#agents)).

## Building

You need the Android SDK (API 35) and a JDK. Gradle downloads the rest,
including the JDK it runs on.

```bash
./gradlew :app:assembleDebug
```

The app is in `app/build/outputs/apk/debug/`. It runs on Android 8.0 (API 26)
and later.

```bash
./gradlew :app:testDebugUnitTest
```

runs the tests.

## Where your data goes

Hosts, passwords and private keys are stored on the phone only. Passwords and
private keys are encrypted with a key held in the Android Keystore. The app
talks to the servers you connect to and to nothing else, unless you turn on AI
suggestions.

## AI suggestions

Off by default. When you turn them on and enter your Anthropic API key, the
app asks Claude what you most likely want to run next. Each request sends the
line you are typing, your recent commands on that host and, if you allow it,
the last lines shown in the terminal. Requests are billed to your key. Nothing
is sent while a program other than the shell has the terminal.

## Agents

To watch Claude Code sessions on a host, the app copies one small Python
script (`app/src/main/assets/agenthub.py`) to `~/.agenthub/` there and adds it
to Claude Code's hooks in `~/.claude/settings.json`, keeping a backup of that
file. The script keeps its own state in `~/.agenthub/`, reads Claude Code's
session files to show a conversation, and touches the settings file only when
you set monitoring up or remove it. "Remove monitoring" in the app takes it
back out of the settings.

A message can reach an agent that runs inside tmux, or one you started from
the app's own terminal. An agent started elsewhere can be read but not written
to.

## Licence

MIT, see [LICENSE](LICENSE). The third-party code it includes or builds on is
listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
