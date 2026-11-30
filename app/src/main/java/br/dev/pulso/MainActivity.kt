package br.dev.pulso

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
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
    primary = Color(0xFFFFAA71),
    onPrimary = Color(0xFF321500),
    background = Color(0xFF101114),
    surface = Color(0xFF101114),
    surfaceContainer = Color(0xFF1B1D23),
    surfaceVariant = Color(0xFF252832),
    outline = Color(0xFF7E818C),
    outlineVariant = Color(0xFF2F323C),
    onSurface = Color(0xFFF5F3F2),
    onSurfaceVariant = Color(0xFFAFB0BC)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { MaterialTheme(colorScheme = colors) { Dashboard() } }
    }
}

@Composable
private fun Dashboard() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val networkInvestigation = remember { NetworkInvestigation() }
    val scroll = rememberLazyListState()
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var memoryHistory by remember { mutableStateOf<List<MemorySample>>(emptyList()) }
    var activityHistory by remember { mutableStateOf<List<ActivitySample>>(emptyList()) }
    var sensorIndex by rememberSaveable { mutableIntStateOf(-1) }
    var pendingReport by rememberSaveable { mutableStateOf<String?>(null) }
    var photosOpen by rememberSaveable { mutableStateOf(false) }
    var investigation by remember { mutableStateOf<List<Snapshot>>(emptyList()) }
    var previousInvestigation by remember { mutableStateOf<List<Snapshot>>(emptyList()) }
    var currentInvestigation by remember { mutableStateOf<List<Snapshot>>(emptyList()) }
    var investigating by remember { mutableStateOf(false) }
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
        // Atualiza o painel a cada dois segundos enquanto a atividade está visível.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previousTraffic: TrafficReading? = null
            while (true) {
                val reading = withContext(Dispatchers.IO) { collectHardware(context) }
                val traffic = TrafficReading.capture()
                activityHistory = (activityHistory + ActivitySample(
                    traffic.rateSince(previousTraffic), reading.batteryTemperatureC
                )).takeLast(30)
                previousTraffic = traffic
                snapshot = reading
                memoryHistory = (memoryHistory + MemorySample(reading.capturedAt, reading.ram?.usedFraction))
                    .takeLast(30)
                delay(2_000)
            }
        }
    }

    BackHandler(photosOpen) { photosOpen = false }
    if (photosOpen) {
        DuplicatePhotosScreen { photosOpen = false }
        return
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
                state = scroll,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    DashboardHeader(snapshot, snapshot?.let { clock.format(it.capturedAt) })
                }
                val reading = snapshot
                if (reading == null) {
                    item { Text("Coletando dados do Android…") }
                } else {
                    // O Compose transforma a última leitura do Android em cartões do painel.
                    item {
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CapacityTile("Memória RAM", reading.ram, RamAccent, Modifier.weight(1f).fillMaxHeight())
                            CapacityTile("Armazenamento interno", reading.storage, StorageAccent, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                    item { MemoryChart(memoryHistory) }
                    item { NetworkPanel(activityHistory, networkInvestigation, scope) }
                    item { TemperaturePanel(activityHistory) }
                    item {
                        Panel("Bateria") {
                            reading.batteryPercent?.let {
                                Text(percent(it), style = MaterialTheme.typography.headlineSmall)
                                LinearProgressIndicator(
                                    progress = { (it / 100).toFloat() },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = StorageAccent,
                                    trackColor = MaterialTheme.colorScheme.outlineVariant
                                )
                            } ?: Text("Nível indisponível")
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
                        CompactSection("Processador", "${reading.logicalProcessors} lógicos") {
                            Text(reading.soc ?: "Modelo do chip indisponível")
                            Text(reading.abis.joinToString().ifEmpty { "Arquitetura indisponível" })
                        }
                    }
                    item {
                        CompactSection("Sensores", reading.sensors.size.toString()) {
                            SensorPanel(reading.sensors, sensorIndex) { sensorIndex = it }
                        }
                    }
                    item {
                        val alerts = reading.findings.count { it.status == Status.ATTENTION }
                        val unavailable = reading.findings.count { it.status == Status.UNAVAILABLE }
                        val summary = when {
                            alerts == 1 -> "1 alerta"
                            alerts > 1 -> "$alerts alertas"
                            unavailable > 0 -> "Leitura parcial"
                            else -> "Sem alertas"
                        }
                        CompactSection("Diagnóstico automático", summary) {
                            reading.findings.forEach { finding ->
                                Text("${finding.status.label} · ${finding.message}",
                                    color = if (finding.status == Status.ATTENTION) Color(0xFFFFD18D)
                                        else MaterialTheme.colorScheme.onSurface)
                            }
                            Button(
                                enabled = pendingReport == null,
                                onClick = {
                                    // Guarda a leitura atual enquanto o usuário escolhe onde salvar.
                                    pendingReport = reading.toJson()
                                    export.launch("pulso-${reading.capturedAt.epochSecond}.json")
                                }
                            ) { Text("Exportar relatório JSON") }
                        }
                    }
                }
                item {
                    SlownessPanel(snapshot, investigating, investigation.size, currentInvestigation, previousInvestigation) {
                        investigating = true
                        investigation = emptyList()
                        scope.launch {
                            try {
                                // Coleta 15 leituras em cerca de 30 segundos e mantém o teste anterior para comparação.
                                repeat(15) {
                                    delay(2_000)
                                    investigation = investigation + withContext(Dispatchers.IO) { collectHardware(context) }
                                }
                                previousInvestigation = currentInvestigation
                                currentInvestigation = investigation
                            } finally {
                                investigating = false
                            }
                        }
                    }
                }
                item {
                    DashboardCard(Modifier.fillMaxWidth().clickable(role = Role.Button) { photosOpen = true }) {
                        SectionLabel("Fotos duplicadas", "Buscar", "›")
                    }
                }
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text("Ruan Dev", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompactSection(title: String, summary: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    DashboardCard(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().clickable(
            role = Role.Button,
            onClickLabel = if (expanded) "Recolher $title" else "Expandir $title"
        ) { expanded = !expanded }) {
            SectionLabel(title, summary, if (expanded) "⌃" else "⌄")
        }
        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                content = content)
        }
    }
}

@Composable
private fun SectionLabel(title: String, summary: String, indicator: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(indicator, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    DashboardCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun DashboardCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        content = content
    )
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
        OutlinedButton(onClick = { expanded = true }) { Text(sensor?.displayLabel() ?: "Selecionar sensor") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sensors.forEachIndexed { position, item ->
                DropdownMenuItem(text = { Text(item.displayLabel()) }, onClick = {
                    select(position)
                    expanded = false
                })
            }
        }
    }
    if (sensor != null) SensorReading(sensor)
}

private fun Sensor.displayLabel(): String {
    val meaning = when (type) {
        Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> "aceleração, incluindo a gravidade"
        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> "velocidade de rotação"
        Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> "campo magnético, usado pela bússola"
        Sensor.TYPE_LIGHT -> "luz do ambiente"
        Sensor.TYPE_PROXIMITY -> "objetos perto da tela"
        Sensor.TYPE_PRESSURE -> "pressão atmosférica"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "temperatura do ambiente"
        Sensor.TYPE_RELATIVE_HUMIDITY -> "umidade do ar"
        Sensor.TYPE_GRAVITY -> "direção e intensidade da gravidade"
        Sensor.TYPE_LINEAR_ACCELERATION -> "aceleração sem o efeito da gravidade"
        Sensor.TYPE_ORIENTATION, Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR,
        Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> "orientação do aparelho"
        Sensor.TYPE_STEP_DETECTOR -> "detecta cada passo"
        Sensor.TYPE_STEP_COUNTER -> "conta os passos"
        Sensor.TYPE_SIGNIFICANT_MOTION -> "detecta movimento significativo"
        Sensor.TYPE_HEART_RATE -> "frequência cardíaca"
        else -> "função não identificada pelo Pulso"
    }
    return "$name ($meaning)"
}

@Composable
private fun SensorReading(sensor: Sensor) {
    val manager = LocalContext.current.getSystemService(SensorManager::class.java)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var reading by remember(sensor) { mutableStateOf<String?>(null) }

    LaunchedEffect(sensor, manager, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            reading = null
            // O Android envia eventos do sensor selecionado. A tela atualiza os valores a cada evento.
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
