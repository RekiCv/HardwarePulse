package com.hardwarepulse

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

data class BatterySnapshot(
    val status: String,
    val health: String,
    val level: Int,
    val voltageVolts: Float?,
    val temperatureCelsius: Float?,
    val technology: String,
    val currentMilliamps: Int?,
    val powerWatts: Float?,
    val healthPercent: Int?,
    val cycleCount: Int?
) {
    companion object {
        fun read(context: Context, intent: Intent?): BatterySnapshot {
            val battery = intent
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val statusCode = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val healthCode = battery?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
            val voltage = battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
            val temperature = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?: Int.MIN_VALUE
            val manager = context.getSystemService(BatteryManager::class.java)
            val currentMicroamps = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                ?: Int.MIN_VALUE
            val currentMa = if (currentMicroamps == Int.MIN_VALUE) null else currentMicroamps / 1000
            val voltageV = voltage.takeIf { it > 0 }?.div(1000f)

            return BatterySnapshot(
                status = when (statusCode) {
                    BatteryManager.BATTERY_STATUS_CHARGING -> "Cargando"
                    BatteryManager.BATTERY_STATUS_DISCHARGING -> "Descargando"
                    BatteryManager.BATTERY_STATUS_FULL -> "Completa"
                    BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "No está cargando"
                    else -> "Desconocido"
                },
                health = when (healthCode) {
                    BatteryManager.BATTERY_HEALTH_GOOD -> "Buena"
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Sobrecalentada"
                    BatteryManager.BATTERY_HEALTH_DEAD -> "Agotada"
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Sobrevoltaje"
                    BatteryManager.BATTERY_HEALTH_COLD -> "Fría"
                    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Fallo reportado"
                    else -> "No disponible"
                },
                level = percent,
                voltageVolts = voltageV,
                temperatureCelsius = temperature.takeIf { it != Int.MIN_VALUE }?.div(10f),
                technology = battery?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
                    ?.takeIf { it.isNotBlank() } ?: "No disponible",
                currentMilliamps = currentMa,
                powerWatts = if (currentMa != null && voltageV != null) {
                    kotlin.math.abs(currentMa) * voltageV / 1000f
                } else {
                    null
                },
                healthPercent = BatteryHealthReader.readPercent(),
                cycleCount = BatteryHealthReader.readCycleCount()
            )
        }
    }
}

object BatteryHealthReader {
    private val supplyDirectories = listOf(
        "/sys/class/power_supply/Battery",
        "/sys/class/power_supply/battery",
        "/sys/class/power_supply/BMS",
        "/sys/class/power_supply/bms"
    )

    fun readPercent(): Int? {
        supplyDirectories.forEach { directory ->
            listOf("charge", "energy").forEach { metric ->
                val full = readLong("$directory/${metric}_full")
                val design = readLong("$directory/${metric}_full_design")
                if (full != null && design != null && full > 0 && design > 0) {
                    return (full.toDouble() * 100.0 / design).roundToInt().coerceIn(0, 100)
                }
            }
        }
        return null
    }

    fun readCycleCount(): Int? = supplyDirectories.firstNotNullOfOrNull { directory ->
        readLong("$directory/cycle_count")?.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    }

    private fun readLong(path: String): Long? = runCatching {
        File(path).readText().trim().toLong()
    }.getOrNull()
}

data class SystemInfoSnapshot(
    val report: String,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    val totalRamBytes: Long,
    val availableRamBytes: Long
)

object SystemInfoReader {
    fun read(context: Context): SystemInfoSnapshot {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalStorage = stat.totalBytes
        val freeStorage = stat.availableBytes
        val cpuFrequencies = readCpuFrequencies()

        val report = buildString {
            appendLine("DISPOSITIVO")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}".trim())
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Parche de seguridad: ${Build.VERSION.SECURITY_PATCH ?: "No disponible"}")
            appendLine()
            appendLine("CPU")
            appendLine("Arquitectura: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Núcleos accesibles: ${Runtime.getRuntime().availableProcessors()}")
            appendLine("Frecuencia actual: ${cpuFrequencies?.first ?: "No expuesta"}")
            appendLine("Frecuencia máxima: ${cpuFrequencies?.second ?: "No expuesta"}")
            appendLine("Uso aproximado: no disponible sin acceso privilegiado")
            appendLine()
            appendLine("MEMORIA")
            appendLine("RAM total: ${formatBytes(memory.totalMem)}")
            appendLine("RAM disponible: ${formatBytes(memory.availMem)}")
            appendLine("RAM usada: ${formatBytes((memory.totalMem - memory.availMem).coerceAtLeast(0))}")
            appendLine()
            appendLine("ALMACENAMIENTO INTERNO")
            appendLine("Total: ${formatBytes(totalStorage)}")
            append("Libre: ${formatBytes(freeStorage)}")
        }
        return SystemInfoSnapshot(
            report = report,
            totalStorageBytes = totalStorage,
            freeStorageBytes = freeStorage,
            totalRamBytes = memory.totalMem,
            availableRamBytes = memory.availMem
        )
    }

    private fun readCpuFrequencies(): Pair<String?, String?>? {
        val frequencies = (0 until Runtime.getRuntime().availableProcessors())
            .map { core ->
                val directory = "/sys/devices/system/cpu/cpu$core/cpufreq"
                val current = readFrequency("$directory/scaling_cur_freq")
                val maximum = readFrequency("$directory/cpuinfo_max_freq")
                current to maximum
            }
        if (frequencies.all { it.first == null && it.second == null }) return null
        val currentKhz = frequencies.mapNotNull { it.first }.takeIf { it.isNotEmpty() }?.average()
        val maximumKhz = frequencies.mapNotNull { it.second }.maxOrNull()
        return formatFrequency(currentKhz) to formatFrequency(maximumKhz?.toDouble())
    }

    private fun readFrequency(path: String): Long? = runCatching {
        File(path).readText().trim().toLong()
    }.getOrNull()

    private fun formatFrequency(khz: Double?): String? =
        khz?.let { String.format(Locale.getDefault(), "%.0f MHz", it / 1000.0) }

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.getDefault(), "%.1f GB", bytes / 1_000_000_000.0)
}
