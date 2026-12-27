package com.example.sshclient.ssh.agents

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.sshclient.MainActivity
import com.example.sshclient.R
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns "an agent needs you" into Android notifications, one per waiting
 * request, and takes them down again once the request is settled.
 */
@Singleton
class AgentNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val manager = NotificationManagerCompat.from(context)

    /** Notification tags currently shown, per host, so stale ones can be removed. */
    private val shown = mutableMapOf<Int, MutableSet<String>>()

    private fun allowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureChannels() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_NEEDS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_NEEDS, "Agents need you", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "An agent is waiting for your permission or your answer"
                }
            )
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Agents finished", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "An agent finished its turn and is waiting for your next message"
                }
            )
        }
    }

    /**
     * Brings the notifications for [profileId] in line with [status].
     * [previous] is each session's status at the last check, used to tell
     * "just finished" from "has been idle all along".
     */
    @Synchronized
    fun update(profileId: Int, hostName: String, status: AgentHubStatus, previous: Map<String, String>) {
        if (!allowed()) return
        ensureChannels()
        val wanted = mutableSetOf<String>()

        for (s in status.sessions) {
            val req = s.pending
            when {
                s.needsYou && req != null -> {
                    val tag = "req:${req.id}"
                    wanted += tag
                    post(profileId, tag, needsNotification(profileId, hostName, s, req, tag))
                }
                s.needsYou -> {
                    // The host knows the agent is waiting but has no details (older helper).
                    val tag = "need:${s.id}"
                    wanted += tag
                    post(
                        profileId, tag,
                        base(profileId, CHANNEL_NEEDS, s.title.ifBlank { "Agent" }, s.activity.ifBlank { "Needs you" }, hostName)
                            .standalone(tag).setPriority(NotificationCompat.PRIORITY_HIGH).build()
                    )
                }
                s.status == "idle" -> {
                    val tag = "done:${s.id}"
                    val before = previous[s.id]
                    val justFinished = before == "working" || before == "needs_permission" || before == "needs_answer"
                    if (justFinished || shown[profileId]?.contains(tag) == true) {
                        wanted += tag
                        if (justFinished) {
                            post(
                                profileId, tag,
                                base(profileId, CHANNEL_DONE, s.title.ifBlank { "Agent" }, "Finished its turn, waiting for you", hostName)
                                    .standalone(tag).setPriority(NotificationCompat.PRIORITY_LOW).build()
                            )
                        }
                    }
                }
            }
        }

        val had = shown.getOrPut(profileId) { mutableSetOf() }
        (had - wanted).forEach { manager.cancel(it, profileId) }
        had.clear()
        had.addAll(wanted)
    }

    @Synchronized
    fun clearHost(profileId: Int) {
        shown.remove(profileId)?.forEach { manager.cancel(it, profileId) }
    }

    @Synchronized
    fun dismiss(profileId: Int, tag: String) {
        manager.cancel(tag, profileId)
        shown[profileId]?.remove(tag)
    }

    private fun post(profileId: Int, tag: String, n: android.app.Notification) {
        runCatching { manager.notify(tag, profileId, n) }
    }

    /**
     * Each alert is its own group. Otherwise Android folds them together
     * with the ongoing session notification and hides the Allow / Deny
     * buttons behind an extra tap.
     */
    private fun NotificationCompat.Builder.standalone(tag: String) = setGroup("agent:$tag")

    private fun openAgents(profileId: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_AGENTS
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_PROFILE_ID, profileId)
        }
        return PendingIntent.getActivity(
            context, 1000 + profileId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun base(profileId: Int, channel: String, title: String, text: String, hostName: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_ssh_notification)
            .setColor(0xFFF2A93B.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(hostName.ifBlank { null })
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(openAgents(profileId))

    private fun needsNotification(
        profileId: Int, hostName: String, s: AgentSession, req: AgentRequest, tag: String
    ): android.app.Notification {
        val question = req.kind == "question"
        val line = if (question) "Asks: ${req.summary}" else "Needs permission: ${req.summary}"
        val big = buildString {
            append(line)
            if (!question && req.detail.isNotBlank() && req.detail != req.summary) {
                append("\n\n").append(req.detail.take(600))
            }
            if (question) {
                req.questions.firstOrNull()?.options?.takeIf { it.isNotEmpty() }?.let { opts ->
                    append("\n\n").append(opts.joinToString("\n") { "• ${it.label}" })
                }
            }
            if (!req.answerable) append("\n\nIt is asking in its own window.")
        }
        val b = base(profileId, CHANNEL_NEEDS, s.title.ifBlank { "Agent" }, line, hostName)
            .standalone(tag)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))

        if (!question && req.answerable && AgentHubClient.SAFE_ID.matches(req.id)) {
            // Allowing lets a command run on the server, so it needs the phone unlocked.
            b.addAction(
                NotificationCompat.Action.Builder(0, "Allow", decide(profileId, req.id, "allow", tag))
                    .setAuthenticationRequired(true).build()
            )
            b.addAction(NotificationCompat.Action.Builder(0, "Deny", decide(profileId, req.id, "deny", tag)).build())
        }
        return b.build()
    }

    private fun decide(profileId: Int, requestId: String, decision: String, tag: String): PendingIntent {
        val intent = Intent(context, AgentActionReceiver::class.java).apply {
            action = ACTION_DECIDE
            putExtra(EXTRA_PROFILE_ID, profileId)
            putExtra(EXTRA_REQUEST_ID, requestId)
            putExtra(EXTRA_DECISION, decision)
            putExtra(EXTRA_TAG, tag)
        }
        return PendingIntent.getBroadcast(
            context, (requestId + decision).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_NEEDS = "agent_needs"
        const val CHANNEL_DONE = "agent_done"
        const val ACTION_OPEN_AGENTS = "com.example.sshclient.action.OPEN_AGENTS"
        const val ACTION_DECIDE = "com.example.sshclient.action.AGENT_DECIDE"
        const val EXTRA_PROFILE_ID = "agent_profile_id"
        const val EXTRA_REQUEST_ID = "agent_request_id"
        const val EXTRA_DECISION = "agent_decision"
        const val EXTRA_TAG = "agent_tag"
    }
}

/**
 * Handles Allow / Deny tapped on a notification. Not exported: only this
 * app's own notifications can reach it, and it accepts nothing but those
 * two words for a request id of the expected shape.
 */
@AndroidEntryPoint
class AgentActionReceiver : BroadcastReceiver() {

    @Inject lateinit var hub: AgentHubClient
    @Inject lateinit var notifier: AgentNotifier

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AgentNotifier.ACTION_DECIDE) return
        val profileId = intent.getIntExtra(AgentNotifier.EXTRA_PROFILE_ID, -1)
        val requestId = intent.getStringExtra(AgentNotifier.EXTRA_REQUEST_ID).orEmpty()
        val decision = intent.getStringExtra(AgentNotifier.EXTRA_DECISION).orEmpty()
        val tag = intent.getStringExtra(AgentNotifier.EXTRA_TAG).orEmpty()
        if (profileId < 0 || !AgentHubClient.SAFE_ID.matches(requestId)) return
        if (decision != "allow" && decision != "deny") return

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val result = withTimeoutOrNull(8_000) { hub.answerPermission(profileId, requestId, decision) }
                if (result != null && result.isSuccess) notifier.dismiss(profileId, tag)
                // On failure the notification stays, so the owner can open the app and see why.
            } finally {
                pending.finish()
            }
        }
    }
}
