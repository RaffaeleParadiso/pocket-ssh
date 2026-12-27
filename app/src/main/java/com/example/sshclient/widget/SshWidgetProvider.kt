package com.example.sshclient.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.sshclient.MainActivity
import com.example.sshclient.R
import dagger.hilt.android.AndroidEntryPoint
import com.example.sshclient.ssh.SshSessionManager
import javax.inject.Inject

@AndroidEntryPoint
class SshWidgetProvider : AppWidgetProvider() {

    @Inject lateinit var sessionManager: SshSessionManager

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val count = sessionManager.active.value.size
        for (id in ids) manager.updateAppWidget(id, buildViews(context, count))
    }

    companion object {
        fun buildViews(context: Context, activeSessions: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.ssh_widget_layout)
            views.setTextViewText(
                R.id.widget_sessions,
                if (activeSessions > 0) "$activeSessions active" else ""
            )
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            val pi = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            return views
        }
    }
}
