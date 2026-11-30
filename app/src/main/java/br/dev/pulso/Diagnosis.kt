package br.dev.pulso

internal data class Capacity(val totalBytes: Long, val availableBytes: Long) {
    val availableFraction: Double
        get() = availableBytes.toDouble() / totalBytes
}

internal enum class Status(val label: String) {
    NORMAL("Normal"), ATTENTION("Atenção"), UNAVAILABLE("Indisponível")
}

internal data class Finding(val id: String, val status: Status, val message: String)

// Aplica critérios de triagem às leituras e registra quais dados estavam indisponíveis.
internal fun diagnose(
    lowMemory: Boolean?,
    storage: Capacity?,
    batteryPercent: Double?,
    batteryTemperatureC: Double?
): List<Finding> = listOf(
    finding("ram", lowMemory, "Android sinalizou pouca memória", "Android sem alerta de memória"),
    finding("storage", storage?.let { it.availableFraction < 0.10 },
        "Menos de 10% de espaço livre", "Pelo menos 10% de espaço livre"),
    finding("battery", batteryPercent?.let { it <= 15 },
        "Bateria em 15% ou menos", "Bateria acima de 15%"),
    finding("battery_temperature", batteryTemperatureC?.let { it >= 45 },
        "Temperatura de 45 °C ou mais", "Temperatura abaixo de 45 °C")
)

private fun finding(id: String, alert: Boolean?, warning: String, normal: String): Finding =
    when (alert) {
        null -> Finding(id, Status.UNAVAILABLE, "Leitura indisponível")
        true -> Finding(id, Status.ATTENTION, warning)
        false -> Finding(id, Status.NORMAL, normal)
    }
