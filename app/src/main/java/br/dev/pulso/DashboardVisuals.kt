package br.dev.pulso

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

internal val RamAccent = Color(0xFFB8A1FF)
internal val StorageAccent = Color(0xFFFFAA71)
internal val LiveAccent = Color(0xFF82DFC1)
internal val Capacity.usedFraction: Float get() = (1.0 - availableFraction).toFloat()

internal data class MemorySample(val time: Instant, val usedFraction: Float?)

@Composable
internal fun DashboardHeader(reading: Snapshot?, updatedAt: String?) {
    val theme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_pulso),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = Color.Unspecified
            )
            Spacer(Modifier.width(8.dp))
            Text("Pulso", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (updatedAt != null) {
                Text("Atualizado às $updatedAt", color = LiveAccent,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.background(LiveAccent.copy(alpha = 0.09f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Visão do dispositivo", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold)
            if (reading != null) {
                Text("${reading.manufacturer} ${reading.model}", color = theme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun CapacityTile(title: String, capacity: Capacity?, accent: Color, modifier: Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.outlineVariant
    val used = capacity?.usedFraction
    DashboardCard(modifier) {
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(title, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val width = 7.dp.toPx()
                    val inset = Offset(width / 2, width / 2)
                    val area = Size(size.width - width, size.height - width)
                    val stroke = Stroke(width, cap = StrokeCap.Round)
                    drawArc(track, -90f, 360f, false, inset, area, style = stroke)
                    if (used != null && used > 0f) {
                        drawArc(accent, -90f, used * 360f, false, inset, area, style = stroke)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(used?.let { "${(it * 100).roundToInt()}%" } ?: "—",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (used != null) Text("ocupado", style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
            Text(
                capacity?.let { "${gib(it.availableBytes)} livres de ${gib(it.totalBytes)}" } ?: "Leitura indisponível",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
internal fun MemoryChart(samples: List<MemorySample>) = Panel("Uso de RAM") {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    Text("Histórico do último minuto", style = MaterialTheme.typography.bodySmall, color = muted)
    val newest = samples.lastOrNull()?.time
    if (newest == null || samples.none { it.usedFraction != null }) {
        Text("Aguardando leituras de RAM.", color = muted)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.height(106.dp), verticalArrangement = Arrangement.SpaceBetween) {
                for (label in listOf("100%", "50%", "0%")) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
            Column(Modifier.weight(1f)) {
                Canvas(Modifier.fillMaxWidth().height(106.dp)) {
                    val inset = 6.dp.toPx()
                    val height = size.height - 2 * inset
                    for (step in 0..2) {
                        val y = inset + height * step / 2
                        drawLine(grid, Offset(0f, y), Offset(size.width, y))
                    }
                    val points = mutableListOf<Offset>()
                    fun drawSegment() {
                        if (points.size == 1) {
                            drawCircle(RamAccent, 3.dp.toPx(), points.single())
                        } else if (points.size > 1) {
                            val line = Path().apply {
                                moveTo(points.first().x, points.first().y)
                                points.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            val fill = Path().apply {
                                addPath(line)
                                lineTo(points.last().x, size.height - inset)
                                lineTo(points.first().x, size.height - inset)
                                close()
                            }
                            drawPath(fill, Brush.verticalGradient(
                                listOf(RamAccent.copy(alpha = 0.36f), Color.Transparent)
                            ))
                            drawPath(line, RamAccent, style = Stroke(2.dp.toPx(),
                                cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        points.clear()
                    }
                    var lastTime: Long? = null
                    samples.forEach { sample ->
                        val time = sample.time.toEpochMilli()
                        val age = newest.toEpochMilli() - time
                        val reading = sample.usedFraction
                        if (reading == null || age !in 0..60_000 || lastTime?.let { time - it !in 1..5_000 } == true) {
                            drawSegment()
                        }
                        if (reading != null && age in 0..60_000) {
                            points += Offset(size.width * (1f - age / 60_000f), inset + height * (1f - reading))
                        }
                        lastTime = time
                    }
                    drawSegment()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("−1 min", style = MaterialTheme.typography.labelSmall, color = muted)
                    Text("Agora", style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
        }
    }
}

private fun gib(bytes: Long) = "%.1f GiB".format(Locale.forLanguageTag("pt-BR"), bytes / 1_073_741_824.0)
