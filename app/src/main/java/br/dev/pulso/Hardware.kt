package br.dev.pulso

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

internal data class Snapshot(
    val capturedAt: Instant,
    val ram: Capacity?,
    val lowMemory: Boolean?,
    val storage: Capacity?,
    val batteryPercent: Double?,
    val batteryTemperatureC: Double?,
    val charging: Boolean?,
    val manufacturer: String,
    val model: String,
    val soc: String?,
    val logicalProcessors: Int,
    val abis: List<String>,
    val sensors: List<Sensor>
) {
    val findings get() = diagnose(lowMemory, storage, batteryPercent, batteryTemperatureC)

    fun toJson(): String = JSONObject().apply {
        put("schema_version", 1)
        put("captured_at", capturedAt.toString())
        put("ram", ram.asJson())
        put("low_memory", lowMemory ?: JSONObject.NULL)
        put("storage", storage.asJson())
        put("battery_percent", batteryPercent ?: JSONObject.NULL)
        put("battery_temperature_c", batteryTemperatureC ?: JSONObject.NULL)
        put("charging", charging ?: JSONObject.NULL)
        put("device", JSONObject().put("manufacturer", manufacturer).put("model", model))
        put("processor", JSONObject().put("soc", soc ?: JSONObject.NULL)
            .put("logical_processors", logicalProcessors).put("abis", JSONArray(abis)))
        put("sensors", JSONArray(sensors.map {
            JSONObject().put("name", it.name).put("vendor", it.vendor).put("type", it.stringType)
        }))
        put("findings", JSONArray(findings.map {
            JSONObject().put("id", it.id).put("status", it.status.name).put("message", it.message)
        }))
    }.toString(2)
}

private fun Capacity?.asJson(): Any = this?.let {
    JSONObject().put("total_bytes", it.totalBytes).put("available_bytes", it.availableBytes)
} ?: JSONObject.NULL

// Reúne as leituras do Android em uma captura usada pelo painel e pelo relatório JSON.
internal fun collectHardware(context: Context): Snapshot {
    val memory = context.getSystemService(ActivityManager::class.java)?.let { manager ->
        ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    }
    val storage = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
    val battery = context.registerReceiver(
        null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    )?.takeUnless { it.hasExtra(BatteryManager.EXTRA_PRESENT) &&
        !it.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) }
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val temperature = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        ?.takeUnless { it == Int.MIN_VALUE }?.div(10.0)

    return Snapshot(
        capturedAt = Instant.now(),
        ram = memory?.takeIf { it.totalMem > 0 && it.availMem in 0..it.totalMem }
            ?.let { Capacity(it.totalMem, it.availMem) },
        lowMemory = memory?.lowMemory,
        storage = storage?.takeIf { it.totalBytes > 0 && it.availableBytes in 0..it.totalBytes }
            ?.let { Capacity(it.totalBytes, it.availableBytes) },
        batteryPercent = if (level != null && scale != null && scale > 0 && level in 0..scale)
            level * 100.0 / scale else null,
        batteryTemperatureC = temperature,
        charging = when (battery?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
            BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        },
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        soc = if (Build.VERSION.SDK_INT >= 31)
            Build.SOC_MODEL.takeUnless { it.isBlank() || it.equals(Build.UNKNOWN, ignoreCase = true) }
        else null,
        logicalProcessors = Runtime.getRuntime().availableProcessors(),
        abis = Build.SUPPORTED_ABIS.toList(),
        sensors = context.getSystemService(SensorManager::class.java)
            ?.getSensorList(Sensor.TYPE_ALL).orEmpty().sortedBy { it.name }
    )
}
