package com.example.sshclient.ui.terminal

/** One thing offered above the keyboard: what is shown, and what tapping it types. */
data class Suggestion(val label: String, val insert: String, val fromAi: Boolean = false)

/**
 * Works out what to offer for a half-typed shell line.
 *
 * It only ever *adds* to what is already typed, so a tap never rewrites
 * the line. Sources, best first:
 *  - whole commands the owner ran before (or saved) that start with the line,
 *  - what the owner usually types next after the same words,
 *  - the names of programs on the host, and a small built-in knowledge of
 *    common tools' sub-commands and options.
 *
 * With an empty line it offers what usually follows the last command.
 */
object CommandSuggester {

    private const val MAX = 8
    private val SPACE = Regex("\\s+")

    /**
     * @param typed what stands after the prompt, up to the cursor
     * @param history this host's commands, newest first
     * @param saved the owner's saved commands
     * @param hostCommands names of programs available on the host
     */
    fun suggest(
        typed: String,
        history: List<String>,
        saved: List<String>,
        hostCommands: Collection<String>
    ): List<Suggestion> {
        val line = typed.trimStart()
        // A line with quotes, pipes and the like is past what this can reason about word by word.
        val out = LinkedHashMap<String, Suggestion>()
        fun offer(label: String, insert: String) {
            if (insert.isEmpty() || out.size >= MAX) return
            out.putIfAbsent(insert, Suggestion(label, insert))
        }

        if (line.isEmpty()) {
            // What usually comes after the command just run, then the favourites.
            val last = history.firstOrNull()
            if (last != null) {
                val followers = HashMap<String, Int>()
                for (i in 1 until history.size) {
                    if (history[i] == last) followers.merge(history[i - 1], 1, Int::plus)
                }
                followers.entries.sortedByDescending { it.value }.take(3)
                    .filter { it.key != last || it.value > 1 }
                    .forEach { offer(it.key, it.key) }
            }
            history.take(300).groupingBy { it }.eachCount().entries
                .sortedByDescending { it.value }.take(6).forEach { offer(it.key, it.key) }
            return out.values.toList()
        }

        val endsWithSpace = line.last().isWhitespace()
        val words = line.trim().split(SPACE)
        val partial = if (endsWithSpace) "" else words.last()
        val before = if (endsWithSpace) words else words.dropLast(1)

        // 1. Whole commands that continue this line.
        val counts = history.groupingBy { it }.eachCount()
        (history.distinct().filter { it.startsWith(line) && it.length > line.length }
            .sortedByDescending { counts[it] ?: 0 }.take(if (before.isEmpty()) 2 else 3) +
            saved.filter { it.startsWith(line) && it.length > line.length && '\n' !in it && '{' !in it }.take(1))
            .forEach { offer(it, it.substring(line.length)) }

        if (before.isEmpty()) {
            // 2. Still on the command's name.
            val used = history.map { it.substringBefore(' ') }.groupingBy { it }.eachCount()
            val names = used.entries.sortedByDescending { it.value }.map { it.key } +
                CommandDictionary.tools.keys +
                hostCommands.sortedBy { it.length }
            names.asSequence()
                .filter { it.startsWith(partial) && it.length > partial.length && it.length <= 40 }
                .distinct().take(MAX)
                .forEach { offer(it, it.substring(partial.length) + " ") }
            return out.values.toList()
        }

        // 3. Past the name: sub-commands, options, and what was typed here before.
        val lead = before.takeWhile { it == "sudo" || it == "time" || it == "nohup" }.size
        val command = before.getOrNull(lead) ?: return out.values.toList()
        val args = before.drop(lead + 1)
        val tool = CommandDictionary.tools[command]
        val sub = args.firstOrNull { !it.startsWith("-") }

        // Words the owner typed at this very point before, after the same words.
        val prefix = before.joinToString(" ") + " "
        val nextWords = history.asSequence()
            .filter { it.startsWith(prefix) }
            .map { it.substring(prefix.length).trimStart().substringBefore(' ') }
            .filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }.toList()

        val candidates = ArrayList<String>()
        if (partial.startsWith("-")) {
            candidates += nextWords.filter { it.startsWith("-") }
            candidates += tool?.subFlags?.get(sub).orEmpty()
            candidates += tool?.flags.orEmpty()
        } else {
            candidates += nextWords.filterNot { it.startsWith("-") }
            if (args.none { !it.startsWith("-") }) candidates += tool?.subs.orEmpty()
            // With nothing typed yet, the usual options are worth showing too.
            if (partial.isEmpty()) {
                candidates += nextWords.filter { it.startsWith("-") }
                candidates += tool?.subFlags?.get(sub).orEmpty()
                candidates += tool?.flags.orEmpty().take(4)
            }
        }
        candidates.asSequence()
            .filter { it.startsWith(partial) && it.length > partial.length && it !in args }
            .distinct()
            .forEach { offer(it, it.substring(partial.length) + if (it.endsWith("=") || it.endsWith("/")) "" else " ") }

        return out.values.toList()
    }

    /**
     * Whether [line] (the cursor's line with nothing typed yet) looks like a
     * shell waiting for a command, as opposed to a program's own prompt or
     * the middle of some output.
     */
    fun looksLikeShellPrompt(line: String): Boolean {
        val p = line.trimEnd()
        if (p.isEmpty() || p.length > 160) return false
        return when (p.last()) {
            '$', '#', '%', '❯', '➜', '✗', '»', 'λ' -> true
            // "C:\Users\me>" yes; ">>>" (Python) and a bare ">" (other programs) no.
            '>' -> p.length > 3 && p.any { it == ':' || it == '\\' || it == '/' || it == '~' || it == '@' } && !p.endsWith(">>")
            else -> false
        }
    }
}

/** What the app knows about common tools without asking the host. */
object CommandDictionary {
    class Tool(
        val subs: List<String> = emptyList(),
        val flags: List<String> = emptyList(),
        val subFlags: Map<String?, List<String>> = emptyMap()
    )

    private fun w(s: String) = s.split(' ').filter { it.isNotEmpty() }

    val tools: Map<String, Tool> = mapOf(
        "git" to Tool(
            subs = w("status pull push commit add checkout switch branch log diff fetch merge rebase stash clone restore reset remote tag show init"),
            flags = w("--version --help"),
            subFlags = mapOf(
                "commit" to w("-m -am --amend --no-edit"),
                "push" to w("origin --force-with-lease -u --tags"),
                "pull" to w("--rebase origin"),
                "checkout" to w("-b --"),
                "switch" to w("-c"),
                "log" to w("--oneline --graph -n -p --stat"),
                "diff" to w("--staged --stat --name-only"),
                "branch" to w("-a -d -D -m"),
                "stash" to w("pop list apply drop -u"),
                "add" to w("-A . -p"),
                "reset" to w("--hard --soft HEAD~1"),
                "clone" to w("--depth")
            )
        ),
        "docker" to Tool(
            subs = w("ps logs exec run compose images build pull stop start restart rm rmi inspect stats system volume network"),
            subFlags = mapOf(
                "ps" to w("-a -q"),
                "logs" to w("-f --tail"),
                "exec" to w("-it"),
                "run" to w("-it --rm -d -p -v --name -e"),
                "compose" to w("up down logs ps pull restart build"),
                "system" to w("prune df"),
                "rm" to w("-f"),
                "build" to w("-t .")
            )
        ),
        "systemctl" to Tool(
            subs = w("status restart start stop enable disable reload daemon-reload list-units is-active"),
            flags = w("--failed --no-pager --user --now")
        ),
        "journalctl" to Tool(flags = w("-u -f -n -e -b --since --no-pager -p -x")),
        "apt" to Tool(subs = w("update upgrade install remove search show autoremove list"), flags = w("-y --upgradable")),
        "apt-get" to Tool(subs = w("update upgrade install remove autoremove"), flags = w("-y")),
        "python3" to Tool(flags = w("-m -c -V -u -i")),
        "python" to Tool(flags = w("-m -c -V -u -i")),
        "pip" to Tool(subs = w("install uninstall list freeze show"), flags = w("-r -U --user")),
        "pip3" to Tool(subs = w("install uninstall list freeze show"), flags = w("-r -U --user")),
        "npm" to Tool(subs = w("install run start test ci update outdated init"), flags = w("-g --save-dev")),
        "npx" to Tool(),
        "node" to Tool(flags = w("-v -e --watch")),
        "ls" to Tool(flags = w("-la -lh -lt -a -R")),
        "cd" to Tool(subs = w(".. ~ - /")),
        "cat" to Tool(), "less" to Tool(), "nano" to Tool(), "vim" to Tool(), "touch" to Tool(),
        "grep" to Tool(flags = w("-r -i -n -v -E -l -c --include=")),
        "find" to Tool(subs = w(". /"), flags = w("-name -type -mtime -size -maxdepth -delete")),
        "tail" to Tool(flags = w("-f -n -F")),
        "head" to Tool(flags = w("-n")),
        "df" to Tool(flags = w("-h -i")),
        "du" to Tool(flags = w("-sh -h --max-depth=")),
        "free" to Tool(flags = w("-h -m")),
        "ps" to Tool(subs = w("aux"), flags = w("-ef -u")),
        "kill" to Tool(flags = w("-9 -15 -HUP")),
        "top" to Tool(), "htop" to Tool(),
        "tar" to Tool(flags = w("-xzf -czf -tzf -xf -C")),
        "curl" to Tool(flags = w("-fsSL -I -X -H -d -o -O -L -s")),
        "wget" to Tool(flags = w("-O -q -c")),
        "ssh" to Tool(flags = w("-p -i -L -R -D -N")),
        "scp" to Tool(flags = w("-r -P -i")),
        "rsync" to Tool(flags = w("-avz --delete --progress -e")),
        "chmod" to Tool(subs = w("+x 644 755 600"), flags = w("-R")),
        "chown" to Tool(flags = w("-R")),
        "mkdir" to Tool(flags = w("-p")),
        "rm" to Tool(flags = w("-rf -r -i")),
        "cp" to Tool(flags = w("-r -a -v")),
        "mv" to Tool(flags = w("-v -n")),
        "tmux" to Tool(subs = w("new attach ls kill-session"), subFlags = mapOf("new" to w("-s"), "attach" to w("-t"), "kill-session" to w("-t"))),
        "claude" to Tool(flags = w("--continue --resume -p --model --version"), subs = w("update mcp doctor")),
        "ufw" to Tool(subs = w("status allow deny enable disable reload")),
        "nginx" to Tool(flags = w("-t -s")),
        "crontab" to Tool(flags = w("-l -e")),
        "ip" to Tool(subs = w("a addr route link")),
        "ss" to Tool(flags = w("-tulpn -ltn")),
        "ping" to Tool(flags = w("-c")),
        "sudo" to Tool(flags = w("-i -u -n")),
        "reboot" to Tool(), "shutdown" to Tool(flags = w("-h now -r now")),
        "uptime" to Tool(), "whoami" to Tool(), "history" to Tool(), "clear" to Tool(), "exit" to Tool(),
        "echo" to Tool(), "export" to Tool(), "source" to Tool(), "which" to Tool(), "man" to Tool(),
        "make" to Tool(subs = w("install clean test build")),
        "kubectl" to Tool(subs = w("get describe logs apply delete exec rollout"), flags = w("-n -f -o -A")),
        "pm2" to Tool(subs = w("list logs restart stop start status save monit")),
        "uv" to Tool(subs = w("run sync add pip venv")),
        "pytest" to Tool(flags = w("-q -x -k -v -s"))
    )
}
