package br.dev.pulso

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class TrafficReading(val millis: Long, val received: Long, val sent: Long) {
    // Os contadores são acumulados. A diferença entre duas leituras dá a taxa em bytes por segundo.
    fun rateSince(previous: TrafficReading?): TrafficRate? {
        if (previous == null || previous.received < 0 || previous.sent < 0 ||
            received < previous.received || sent < previous.sent) return null
        val elapsed = millis - previous.millis
        if (elapsed <= 0 || elapsed > 6_000) return null
        return TrafficRate((received - previous.received) * 1_000.0 / elapsed,
            (sent - previous.sent) * 1_000.0 / elapsed)
    }

    companion object {
        fun capture() = TrafficReading(SystemClock.elapsedRealtime(), TrafficStats.getTotalRxBytes(),
            TrafficStats.getTotalTxBytes())
    }
}

internal data class TrafficRate(val down: Double, val up: Double) {
    val total get() = down + up
}

internal data class ActivitySample(val traffic: TrafficRate?, val temperature: Double?)

internal class NetworkInvestigation {
    var running by mutableStateOf(false)
        private set
    private var result by mutableStateOf<NetworkResult?>(null)
    private var permissionNeeded by mutableStateOf(false)
    private var settingsUnavailable by mutableStateOf(false)

    fun investigate(context: Context, scope: CoroutineScope) {
        if (running) return
        permissionNeeded = !hasUsageAccess(context)
        settingsUnavailable = false
        result = null
        if (permissionNeeded) return
        running = true
        scope.launch {
            try {
                result = withContext(Dispatchers.IO) { readNetworkReport(context) }
            } finally {
                running = false
            }
        }
    }

    @Composable
    fun Details() {
        val context = LocalContext.current
        if (permissionNeeded) {
            Text("Ative o acesso ao uso para o Pulso e toque em Investigar rede novamente.",
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    settingsUnavailable = true
                }
            }) { Text("Abrir acesso ao uso") }
            if (settingsUnavailable) Text("Procure por Acesso ao uso nas configurações do Android.")
        }
        result?.let { report ->
            Text("Consumo registrado por app · últimas 24 h", style = MaterialTheme.typography.titleSmall)
            if (report.transports.isEmpty()) {
                Text("O Android não disponibilizou o histórico de rede.")
            } else {
                Text(report.transports.joinToString(" + "), style = MaterialTheme.typography.labelMedium)
                if (report.apps.isEmpty()) Text("Nenhum tráfego de apps registrado nesse período.")
                report.apps.forEach { app ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(app.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("${amount(app.bytes.toDouble())} · ${app.share}%",
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private data class AppTraffic(val name: String, val bytes: Long, val share: Int)
private data class NetworkResult(val transports: List<String>, val apps: List<AppTraffic>)

@Suppress("DEPRECATION")
private fun hasUsageAccess(context: Context): Boolean =
    context.getSystemService(AppOpsManager::class.java)?.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
    ) == AppOpsManager.MODE_ALLOWED

@Suppress("DEPRECATION")
private fun readNetworkReport(context: Context): NetworkResult {
    // Soma o histórico de Wi-Fi e dados móveis por UID e calcula a participação no tráfego dos apps.
    val manager = context.getSystemService(NetworkStatsManager::class.java)
        ?: return NetworkResult(emptyList(), emptyList())
    val end = System.currentTimeMillis()
    val start = end - 86_400_000L
    val totals = mutableMapOf<Int, Long>()
    val transports = listOf(ConnectivityManager.TYPE_WIFI to "Wi-Fi",
        ConnectivityManager.TYPE_MOBILE to "Dados móveis").mapNotNull { (type, label) ->
        val bytesByUid = runCatching {
            manager.querySummary(type, null, start, end)?.use { stats ->
                val bucket = NetworkStats.Bucket()
                buildMap<Int, Long> {
                    while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                        val bytes = bucket.rxBytes + bucket.txBytes
                        if (bucket.uid >= Process.FIRST_APPLICATION_UID && bytes > 0) {
                            put(bucket.uid, getOrDefault(bucket.uid, 0L) + bytes)
                        }
                    }
                }
            }
        }.getOrNull() ?: return@mapNotNull null
        bytesByUid.forEach { (uid, bytes) -> totals[uid] = totals.getOrDefault(uid, 0L) + bytes }
        label
    }
    val totalBytes = totals.values.sum().toDouble()
    val packages = context.packageManager
    val apps = totals.entries.sortedByDescending { it.value }.take(3).map { (uid, bytes) ->
        val names = packages.getPackagesForUid(uid).orEmpty()
        val name = when (names.size) {
            0 -> "App não identificado · UID $uid"
            1 -> runCatching { packages.getApplicationInfo(names.single(), 0).loadLabel(packages).toString() }
                .getOrDefault(names.single())
            else -> "Apps com UID compartilhado · $uid"
        }
        AppTraffic(name, bytes, (100 * bytes / totalBytes).roundToInt())
    }
    return NetworkResult(transports, apps)
}

@Composable
internal fun NetworkPanel(history: List<ActivitySample>, investigation: NetworkInvestigation, scope: CoroutineScope) =
    Panel("Taxa de rede") {
        val context = LocalContext.current
        val rate = history.lastOrNull()?.traffic
        if (rate == null) {
            Text("Aguardando leitura de tráfego.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("${amount(rate.total)}/s", style = MaterialTheme.typography.headlineSmall)
            val downShare = if (rate.total > 0) (100 * rate.down / rate.total).roundToInt() else null
            Text("↓ ${amount(rate.down)}/s  ·  ↑ ${amount(rate.up)}/s",
                style = MaterialTheme.typography.bodySmall)
            Text(downShare?.let { "$it% recebido · ${100 - it}% enviado" } ?: "Sem tráfego neste intervalo",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val values = history.map { it.traffic?.total }
        MiniGraph(values, LiveAccent, 0.0, (values.filterNotNull().maxOrNull() ?: 0.0).coerceAtLeast(1.0))
        OutlinedButton(enabled = !investigation.running,
            onClick = { investigation.investigate(context, scope) }) {
            Text(if (investigation.running) "Consultando…" else "Investigar rede")
        }
        investigation.Details()
    }

@Composable
internal fun TemperaturePanel(history: List<ActivitySample>) = Panel("Temperatura da bateria") {
    var showAnalysis by rememberSaveable { mutableStateOf(false) }
    val temperature = history.lastOrNull()?.temperature
    val values = history.map { it.temperature }
    val readings = values.filterNotNull()
    Text(temperature?.let(::degrees) ?: "Leitura indisponível", style = MaterialTheme.typography.headlineSmall)
    MiniGraph(values, StorageAccent, minOf(20.0, readings.minOrNull() ?: 20.0),
        maxOf(50.0, readings.maxOrNull() ?: 50.0))
    OutlinedButton(onClick = { showAnalysis = !showAnalysis }) {
        Text(if (showAnalysis) "Fechar resumo" else "Investigar temperatura")
    }
    if (showAnalysis) {
        val peak = readings.maxOrNull()
        val conclusion = when {
            peak == null -> "O Android não disponibilizou a temperatura da bateria."
            peak >= 45 -> "A bateria chegou a ${degrees(peak)}. Pause tarefas pesadas e deixe o aparelho esfriar."
            else -> "Sem alerta no intervalo · pico de ${degrees(peak)}."
        }
        Text(conclusion, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MiniGraph(values: List<Double?>, accent: Color, min: Double, max: Double) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(54.dp)) {
        val inset = 4.dp.toPx()
        val bottom = size.height - inset
        for (step in 0..2) {
            val y = inset + (bottom - inset) * step / 2
            drawLine(grid, Offset(inset, y), Offset(size.width - inset, y))
        }
        val points = mutableListOf<Offset>()
        fun segment() {
            if (points.size == 1) drawCircle(accent, 3.dp.toPx(), points.single())
            if (points.size >= 2) {
                val line = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(points.last().x, bottom)
                    lineTo(points.first().x, bottom)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent)))
                drawPath(line, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            points.clear()
        }
        values.forEachIndexed { index, value ->
            if (value == null) segment()
            else {
                val x = inset + (size.width - 2 * inset) * (30 - values.size + index) / 29
                val fraction = ((value - min) / (max - min)).coerceIn(0.0, 1.0)
                points += Offset(x, bottom - (bottom - inset) * fraction.toFloat())
            }
        }
        segment()
    }
    Text("Últimas 30 leituras", style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val ptBr = Locale.forLanguageTag("pt-BR")
private fun degrees(value: Double) = "%.1f °C".format(ptBr, value)
private fun amount(bytes: Double) = when {
    bytes >= 1_073_741_824 -> "%.1f GiB".format(ptBr, bytes / 1_073_741_824)
    bytes >= 1_048_576 -> "%.1f MiB".format(ptBr, bytes / 1_048_576)
    bytes >= 1024 -> "%.1f KiB".format(ptBr, bytes / 1024)
    else -> "%.0f B".format(ptBr, bytes)
}
