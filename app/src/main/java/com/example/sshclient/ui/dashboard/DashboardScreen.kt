package com.example.sshclient.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.LedYellow
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onBack: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(ui.connected) {
        if (ui.connected && ui.results.isEmpty()) viewModel.refreshAll()
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Server health",
                subtitle = ui.profileLabel.ifBlank { null },
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshAll() },
                        enabled = ui.connected && !ui.anyRunning
                    ) { Icon(Icons.Default.Refresh, "Refresh all") }
                }
            )
        }
    ) { padding ->
        if (!ui.connected) {
            EmptyState(
                icon = Icons.Outlined.MonitorHeart,
                title = "No session to this host",
                message = "Open a terminal session first. Health checks run through it.",
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ui.probes, key = { it.id }) { probe ->
                ProbeCard(
                    probe = probe,
                    result = ui.results[probe.id],
                    onRefresh = { viewModel.refresh(probe.id) }
                )
            }
        }
    }
}

// ── Card shell ───────────────────────────────────────────────────────────

@Composable
private fun ProbeCard(
    probe: Probe,
    result: ProbeResult?,
    onRefresh: () -> Unit
) {
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    var rawExpanded by remember(probe.id) { mutableStateOf(false) }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = iconFor(probe.id),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(probe.title, style = MaterialTheme.typography.titleMedium)
                    if (result != null && result.runAtMs > 0L) {
                        Text(
                            "Updated ${timeFmt.format(Date(result.runAtMs))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            probe.command,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (result?.running == true) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, "Refresh")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (result == null) {
                Text(
                    "Not checked yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            if (result.isError) {
                ErrorOutput(result.output)
            } else {
                when (probe.id) {
                    "uptime" -> UptimeView(result.output)
                    "memory" -> MemoryView(result.output)
                    "disk" -> DiskView(result.output)
                    "failed" -> FailedServicesView(result.output)
                    else -> RawOutput(result.output)
                }

                // Always offer "show raw" toggle below the parsed view
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { rawExpanded = !rawExpanded },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (rawExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (rawExpanded) "Hide raw output" else "Show raw output",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(
                    visible = rawExpanded,
                    enter = expandVertically(),
                    exit = shrinkVertically()
                ) {
                    Box(Modifier.padding(top = 6.dp)) { RawOutput(result.output) }
                }
            }
        }
    }
}

private fun iconFor(id: String): ImageVector = when (id) {
    "uptime" -> Icons.Default.Schedule
    "memory" -> Icons.Default.Memory
    "disk" -> Icons.Default.Storage
    "failed" -> Icons.Default.ErrorOutline
    else -> Icons.Default.Code
}

// ── Renderers ────────────────────────────────────────────────────────────

@Composable
private fun UptimeView(text: String) {
    val parsed = remember(text) { parseUptime(text) }
    if (parsed == null) { RawOutput(text); return }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Up ", style = MaterialTheme.typography.bodyMedium)
            Text(
                parsed.uptime,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (parsed.users != null) {
                Spacer(Modifier.weight(1f))
                AssistChip(
                    onClick = {},
                    leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(16.dp)) },
                    label = { Text("${parsed.users} user${if (parsed.users == 1) "" else "s"}") }
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            LoadChip("Load, 1 min", parsed.load1)
            LoadChip("5 min", parsed.load5)
            LoadChip("15 min", parsed.load15)
        }
    }
}

@Composable
private fun RowScope.LoadChip(label: String, value: Double) {
    val color = loadColor(value)
    Surface(
        modifier = Modifier.weight(1f),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.small
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Text(
                "%.2f".format(value),
                style = MaterialTheme.typography.titleMedium,
                color = color
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryView(text: String) {
    val parsed = remember(text) { parseFreeOutput(text) }
    if (parsed == null || parsed.mem == null) { RawOutput(text); return }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        UsageBar(
            label = "RAM",
            usedLabel = parsed.mem.used,
            totalLabel = parsed.mem.total,
            fraction = parsed.mem.usedFraction
        )
        if (parsed.swap != null && parsed.swap.totalBytes > 0) {
            UsageBar(
                label = "Swap",
                usedLabel = parsed.swap.used,
                totalLabel = parsed.swap.total,
                fraction = parsed.swap.usedFraction
            )
        }
        if (parsed.mem.available != null) {
            Text(
                "Available: ${parsed.mem.available}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DiskView(text: String) {
    val rows = remember(text) { parseDfOutput(text) }
    if (rows.isEmpty()) { RawOutput(text); return }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            UsageBar(
                label = row.mount,
                usedLabel = row.used,
                totalLabel = row.size,
                fraction = row.usedFraction,
                subtitle = row.filesystem
            )
        }
    }
}

@Composable
private fun FailedServicesView(text: String) {
    val parsed = remember(text) { parseSystemctlFailed(text) }
    if (parsed == null) { RawOutput(text); return }

    if (parsed.failed.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.CheckCircle,
                null,
                tint = LedGreen
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "All units running",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Error,
                    null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${parsed.failed.size} failed unit${if (parsed.failed.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            parsed.failed.forEach { unit ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        unit,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

// ── Shared widgets ───────────────────────────────────────────────────────

@Composable
private fun UsageBar(
    label: String,
    usedLabel: String,
    totalLabel: String,
    fraction: Float,
    subtitle: String? = null
) {
    val safe = fraction.coerceIn(0f, 1f)
    val pct = (safe * 100).toInt()
    val color = usageColor(safe)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                "$usedLabel of $totalLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Text("$pct%", style = MaterialTheme.typography.labelLarge, color = color)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { safe },
            modifier = Modifier.fillMaxWidth(),
            color = color
        )
    }
}

@Composable
private fun RawOutput(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text,
            modifier = Modifier
                .padding(10.dp)
                .horizontalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ErrorOutput(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Default.Error,
                null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            )
        }
    }
}

@Composable
private fun usageColor(fraction: Float): Color = when {
    fraction >= 0.9f -> MaterialTheme.colorScheme.error
    fraction >= 0.7f -> LedYellow
    else -> LedGreen
}

@Composable
private fun loadColor(value: Double): Color = when {
    value >= 4.0 -> MaterialTheme.colorScheme.error
    value >= 2.0 -> LedYellow
    else -> MaterialTheme.colorScheme.onSurface
}
