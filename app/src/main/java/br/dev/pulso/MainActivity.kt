package br.dev.pulso

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val locale = Locale.forLanguageTag("pt-BR")
private val clock = DateTimeFormatter.ofPattern("HH:mm:ss", locale)
    .withZone(ZoneId.systemDefault())
private val colors = darkColorScheme(
    primary = Color(0xFF66E6BE),
    onPrimary = Color(0xFF052820),
    surface = Color(0xFF0D161F),
    surfaceContainer = Color(0xFF18252F),
    onSurface = Color(0xFFE9F4F4),
    onSurfaceVariant = Color(0xFFB2C3CB)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = colors) { Dashboard() } }
    }
}

@Composable
private fun Dashboard() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var sensorIndex by rememberSaveable { mutableIntStateOf(-1) }
    var pendingReport by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val report = pendingReport
        pendingReport = null
        if (uri != null && report != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                    true
                } catch (_: java.io.IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
            }
            Toast.makeText(context, if (saved) "Relatório salvo" else "Falha ao salvar relatório", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                snapshot = withContext(Dispatchers.IO) { collectHardware(context) }
                delay(2_000)
            }
        }
    }

    Scaffold { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets).widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Pulso", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                Text("Diagnóstico do dispositivo", style = MaterialTheme.typography.titleMedium)
            }
            val reading = snapshot
            if (reading == null) {
                item { Text("Coletando dados do Android…") }
            } else {
                item {
                    Text("${reading.manufacturer} ${reading.model}")
                    Text("Última leitura às ${clock.format(reading.capturedAt)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item { CapacityPanel("Memória RAM", reading.ram) }
                item { CapacityPanel("Armazenamento interno", reading.storage) }
                item {
                    Panel("Bateria") {
                        Text(reading.batteryPercent?.let { percent(it) } ?: "Nível indisponível",
                            style = MaterialTheme.typography.headlineSmall)
                        Text(reading.batteryTemperatureC?.let { "%.1f °C".format(locale, it) }
                            ?: "Temperatura indisponível")
                        Text(when (reading.charging) {
                            true -> "Carregando ou com carga completa"
                            false -> "Sem carregar"
                            null -> "Estado de carga indisponível"
                        })
                    }
                }
                item {
                    Panel("Processador") {
                        Text(reading.soc ?: "Modelo do chip indisponível")
                        Text("${reading.logicalProcessors} processadores lógicos disponíveis ao app")
                        Text(reading.abis.joinToString().ifEmpty { "Arquitetura indisponível" })
                    }
                }
                item {
                    Panel("Sensores (${reading.sensors.size})") {
                        SensorPanel(reading.sensors, sensorIndex) { sensorIndex = it }
                    }
                }
                item {
                    Panel("Diagnóstico automático") {
                        reading.findings.forEach { finding ->
                            Text("${finding.status.label} · ${finding.message}",
                                color = if (finding.status == Status.ATTENTION) Color(0xFFFFD18D)
                                    else MaterialTheme.colorScheme.onSurface)
                        }
                        Button(
                            enabled = pendingReport == null,
                            onClick = {
                                pendingReport = reading.toJson()
                                export.launch("pulso-${reading.capturedAt.epochSecond}.json")
                            }
                        ) { Text("Exportar relatório JSON") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    )) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun CapacityPanel(title: String, capacity: Capacity?) = Panel(title) {
    if (capacity == null) {
        Text("Leitura indisponível")
    } else {
        Text("${gib(capacity.availableBytes)} disponíveis de ${gib(capacity.totalBytes)}")
        LinearProgressIndicator(
            progress = { 1f - capacity.availableFraction.toFloat() },
            modifier = Modifier.fillMaxWidth()
        )
        Text("${percent((1 - capacity.availableFraction) * 100)} ocupado")
    }
}

@Composable
private fun SensorPanel(sensors: List<Sensor>, index: Int, select: (Int) -> Unit) {
    if (sensors.isEmpty()) {
        Text("Nenhum sensor informado pelo Android")
        return
    }
    var expanded by remember { mutableStateOf(false) }
    val sensor = sensors.getOrNull(index)
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(sensor?.name ?: "Selecionar sensor") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sensors.forEachIndexed { position, item ->
                DropdownMenuItem(text = { Text(item.name) }, onClick = {
                    select(position)
                    expanded = false
                })
            }
        }
    }
    if (sensor != null) SensorReading(sensor)
}

@Composable
private fun SensorReading(sensor: Sensor) {
    val manager = LocalContext.current.getSystemService(SensorManager::class.java)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var reading by remember(sensor) { mutableStateOf<String?>(null) }

    LaunchedEffect(sensor, manager, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            reading = null
            val listener = object : SensorEventListener {
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                override fun onSensorChanged(event: SensorEvent) {
                    reading = event.values.joinToString(" / ") { "%.2f".format(locale, it) }
                }
            }
            val registered = try {
                manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL) == true
            } catch (_: SecurityException) {
                false
            }
            if (registered) {
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    manager?.unregisterListener(listener)
                }
            } else {
                reading = "Leitura ao vivo indisponível"
            }
        }
    }

    Text(sensor.stringType, style = MaterialTheme.typography.bodySmall)
    Text(reading ?: "Aguardando evento do sensor…")
}

private fun percent(value: Double) = "%.1f%%".format(locale, value)
private fun gib(bytes: Long) = "%.1f GiB".format(locale, bytes / 1_073_741_824.0)
