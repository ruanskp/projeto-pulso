package br.dev.pulso

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun SlownessPanel(
    snapshot: Snapshot?,
    running: Boolean,
    sampleCount: Int,
    latest: List<Snapshot>,
    previous: List<Snapshot>,
    start: () -> Unit
) = CompactSection("Investigar lentidão", when {
    running -> "$sampleCount/15"
    latest.isNotEmpty() -> "Resultado"
    else -> "~30 s"
}) {
    var question by rememberSaveable { mutableStateOf<String?>(null) }
    val questions = listOf(
        Triple("storage", "Meu armazenamento está cheio?", "Revise arquivos grandes e fotos duplicadas para liberar espaço."),
        Triple("ram", "Está faltando memória RAM?", "Feche apps pesados que você não esteja usando e repita o teste."),
        Triple("battery_temperature", "O celular está esquentando?", "Pause jogos ou gravações e deixe o aparelho esfriar antes de repetir.")
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Teste de 30 s", style = MaterialTheme.typography.labelLarge)
        Button(enabled = !running, onClick = start) {
            Text(when {
                running -> "$sampleCount/15 leituras"
                latest.isEmpty() -> "Iniciar"
                else -> "Repetir"
            })
        }
    }
    if (latest.isNotEmpty()) {
        val metrics = listOf("storage" to "Armazenamento", "ram" to "RAM", "battery_temperature" to "Temperatura")
        val statuses = latest.flatMap { it.findings }.groupBy({ it.id }, { it.status })
        val flagged = metrics.filter { (id, _) -> Status.ATTENTION in statuses[id].orEmpty() }
        val missing = metrics.filter { (id, _) -> statuses[id].orEmpty().none { it != Status.UNAVAILABLE } }
        val conclusion = when {
            flagged.isNotEmpty() -> "Possíveis fatores de lentidão · ${flagged.joinToString { it.second }}"
            missing.size == metrics.size -> "Teste inconclusivo. O Android não forneceu leituras."
            else -> "Nenhum sinal de lentidão nos itens que puderam ser avaliados."
        }
        Text(conclusion, style = MaterialTheme.typography.titleSmall,
            color = if (flagged.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
        if (flagged.isNotEmpty()) {
            questions.filter { (id, _, _) -> flagged.any { it.first == id } }.forEach { (_, _, tip) ->
                Text(tip, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (missing.isNotEmpty() && missing.size < metrics.size) {
            Text("Sem leitura · ${missing.joinToString { it.second }}", style = MaterialTheme.typography.bodySmall)
        }
        Text("Alertas por leituras disponíveis", style = MaterialTheme.typography.labelMedium)
        metrics.forEach { (id, label) ->
            val before = if (previous.isEmpty()) "" else "${alertRatio(previous, id)} → "
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label)
                Text(before + alertRatio(latest, id))
            }
        }
        if (previous.isNotEmpty()) {
            Text("Anterior → atual", style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider()
    }
    Text("Perguntas rápidas", style = MaterialTheme.typography.labelMedium)
    questions.forEach { (id, label, tip) ->
        TextButton(onClick = { question = if (question == id) null else id }) { Text(label) }
        if (question == id) {
            val finding = snapshot?.findings?.first { it.id == id }
            Text(finding?.message ?: "Aguardando leitura do Android.")
            if (finding?.status == Status.ATTENTION || latest.any { sample ->
                    sample.findings.any { it.id == id && it.status == Status.ATTENTION }
                }) Text(tip, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun alertRatio(samples: List<Snapshot>, id: String): String {
    val readings = samples.map { sample -> sample.findings.first { it.id == id }.status }
    val available = readings.count { it != Status.UNAVAILABLE }
    return if (available == 0) "—" else "${readings.count { it == Status.ATTENTION }}/$available"
}
