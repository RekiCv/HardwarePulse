package com.hardwarepulse

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity(), SensorEventListener {
    private enum class Screen(val title: String) {
        BATTERY("Batería"),
        SYSTEM("Sistema"),
        SENSORS("Sensores"),
        PRIVACY("Enlaces")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private var screen = Screen.BATTERY
    private var resumed = false
    private var batteryReceiverRegistered = false
    private var isRecording = false
    private var currentBatteryIntent: Intent? = null
    private var batteryLevelView: TextView? = null
    private var batteryStatusView: TextView? = null
    private var batteryGaugeView: BatteryGaugeView? = null
    private var batteryUpdatedView: TextView? = null
    private var batteryAdviceView: TextView? = null
    private val batteryMetricViews = mutableMapOf<String, TextView>()
    private var historyView: BatteryHistoryView? = null
    private var historyContainer: LinearLayout? = null
    private var historyButton: Button? = null
    private var sensorManager: SensorManager? = null
    private val sensorValueViews = mutableMapOf<Sensor, TextView>()
    private var sensorListContainer: LinearLayout? = null
    private var sensorCountView: TextView? = null
    private var availableSensors: List<Sensor> = emptyList()
    private var sensor3dView: Sensor3DView? = null
    private var sensorOrientationText: TextView? = null
    private val accelerationValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val inclinationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var hasAcceleration = false
    private var hasMagneticField = false
    private var hasRotationVectorSensor = false
    private var hasAccelMagOrientationSensors = false
    private var lastGyroscopeTimestamp = 0L
    private var gyroYaw = 0f
    private var gyroPitch = 0f
    private var gyroRoll = 0f
    private var hasOrientationReference = false
    private var referenceYaw = 0f
    private var referencePitch = 0f
    private var referenceRoll = 0f
    private var sharedTextField: EditText? = null
    private var shareStatus: TextView? = null
    private var sharedText = ""
    private var torchCameraId: String? = null
    private var torchEnabled = false
    private var torchStatus: TextView? = null
    private var screenTest = false
    private var testColorIndex = 0
    private val testColors = intArrayOf(Color.BLACK, Color.WHITE, Color.RED, Color.GREEN, Color.BLUE)
    private var toneGenerator: ToneGenerator? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            currentBatteryIntent = intent
            if (screen == Screen.BATTERY) updateBatteryViews()
        }
    }

    private val batteryPoll = object : Runnable {
        override fun run() {
            if (!resumed || screen != Screen.BATTERY) return
            updateBatteryViews()
            mainHandler.postDelayed(this, 2_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorManager = getSystemService(SensorManager::class.java)
        screen = savedInstanceState?.getString(STATE_SCREEN)
            ?.let { saved -> Screen.entries.firstOrNull { it.name == saved } }
            ?: Screen.BATTERY
        sharedText = savedInstanceState?.getString(STATE_SHARED_TEXT).orEmpty()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(palette.background)
        }
        setContentView(root)
        handleShareIntent(intent)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SCREEN, screen.name)
        outState.putString(STATE_SHARED_TEXT, sharedTextField?.text?.toString() ?: sharedText)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(batteryReceiver, filter)
        }
        batteryReceiverRegistered = true
        syncActiveScreen()
    }

    override fun onPause() {
        resumed = false
        mainHandler.removeCallbacks(batteryPoll)
        sensorManager?.unregisterListener(this)
        isRecording = false
        historyButton?.text = "Iniciar registro"
        historyContainer?.visibility = View.GONE
        setTorch(false)
        if (batteryReceiverRegistered) {
            unregisterReceiver(batteryReceiver)
            batteryReceiverRegistered = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        toneGenerator?.release()
        toneGenerator = null
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        update3dOrientation(event)
        val view = sensorValueViews[event.sensor] ?: return
        val values = event.values.joinToString("   ") { String.format(Locale.getDefault(), "%.3f", it) }
        view.text = values
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (screenTest) {
            exitScreenTest()
        } else {
            super.onBackPressed()
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        sharedText = text
        screen = Screen.PRIVACY
    }

    private fun render() {
        sensorManager?.unregisterListener(this)
        sensorValueViews.clear()
        batteryMetricViews.clear()
        root.removeAllViews()
        root.setBackgroundColor(palette.background)
        root.addView(label("HardwarePulse", 23f, true).apply {
            setPadding(0, dp(4), 0, dp(10))
        })
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        Screen.entries.forEach { item ->
            val button = TextView(this).apply {
                text = item.title
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(if (screen == item) palette.accent else palette.muted)
                background = roundedBackground(if (screen == item) palette.accentSoft else palette.card)
                setPadding(dp(4), dp(11), dp(4), dp(11))
                setOnClickListener {
                    if (screen != item) {
                        screen = item
                        isRecording = false
                        render()
                    }
                }
            }
            tabs.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(5)
            })
        }
        root.addView(tabs)
        root.addView(
            View(this).apply { setBackgroundColor(palette.divider) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        )

        val content = when (screen) {
            Screen.BATTERY -> batteryScreen()
            Screen.SYSTEM -> systemScreen()
            Screen.SENSORS -> sensorsScreen()
            Screen.PRIVACY -> privacyScreen()
        }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        syncActiveScreen()
    }

    private fun batteryScreen(): View {
        val body = column()
        body.addView(sectionHeader("Batería y carga", "Lecturas en vivo del sistema"))
        val hero = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(column().apply {
                addView(label("NIVEL ACTUAL", 11f, true).apply {
                    setTextColor(palette.muted)
                    setPadding(0, 0, 0, dp(4))
                })
                batteryLevelView = label("—%", 38f, true).apply {
                    setPadding(0, 0, 0, dp(5))
                }
                addView(batteryLevelView)
                batteryStatusView = label("Leyendo estado…", 15f, true).apply {
                    setPadding(0, 0, 0, dp(5))
                }
                addView(batteryStatusView)
                batteryUpdatedView = label("Actualizando…", 11f, false).apply {
                    setPadding(0, dp(4), 0, 0)
                }
                addView(batteryUpdatedView)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            batteryGaugeView = BatteryGaugeView(this@MainActivity)
            addView(batteryGaugeView, LinearLayout.LayoutParams(dp(108), dp(108)))
        }
        body.addView(card(hero, palette.cardSecondary))

        body.addView(sectionTitle("Estado detallado"))
        body.addView(row().apply {
            addView(metricTile("health", "ESTADO"), metricParams())
            addView(metricTile("healthPercent", "SALUD %"), metricParams())
        })
        body.addView(row().apply {
            addView(metricTile("voltage", "VOLTAJE"), metricParams())
            addView(metricTile("temperature", "TEMPERATURA"), metricParams())
        })
        body.addView(row().apply {
            addView(metricTile("current", "CORRIENTE"), metricParams())
            addView(metricTile("power", "POTENCIA EST."), metricParams())
        })
        body.addView(row().apply {
            addView(metricTile("speed", "CARGA"), metricParams())
            addView(metricTile("cycles", "CICLOS"), metricParams())
        })
        batteryMetricViews["technology"] = label("", 13f, false)
        body.addView(card(column().apply {
            addView(label("TECNOLOGÍA", 10f, true).apply {
                setTextColor(palette.muted)
                setPadding(dp(12), dp(10), dp(12), 0)
            })
            addView(batteryMetricViews["technology"])
        }))
        body.addView(label(
            "Salud % y ciclos solo aparecen si el fabricante expone esos datos de capacidad.",
            11f,
            false
        ))

        batteryAdviceView = label("", 13f, false)
        body.addView(card(batteryAdviceView!!, palette.accentSoft))

        val actions = row()
        actions.addView(button("Actualizar") { updateBatteryViews() }, weightedButtonParams())
        actions.addView(button("Copiar resumen") {
            val snapshot = BatterySnapshot.read(this, currentBatteryIntent)
            val summary = buildString {
                appendLine("HardwarePulse · Batería")
                appendLine("Estado: ${snapshot.status} · ${snapshot.level.takeIf { it >= 0 }?.let { "$it%" } ?: "No disponible"}")
                appendLine("Salud: ${snapshot.health}")
                appendLine("Salud estimada: ${snapshot.healthPercent?.let { "$it%" } ?: "No expuesta"}")
                appendLine("Temperatura: ${snapshot.temperatureCelsius?.let { format(it, "%.1f °C") } ?: "No disponible"}")
                appendLine("Voltaje: ${snapshot.voltageVolts?.let { format(it, "%.2f V") } ?: "No disponible"}")
                append("Corriente: ${snapshot.currentMilliamps?.let { "$it mA" } ?: "No expuesta"}")
            }
            copyToClipboard("Resumen de batería", summary)
        }, weightedButtonParams())
        body.addView(actions)

        historyButton = button("Iniciar registro") {
            isRecording = !isRecording
            historyButton?.text = if (isRecording) "Detener registro" else "Iniciar registro"
            historyContainer?.visibility = if (isRecording) View.VISIBLE else View.GONE
            if (isRecording) {
                historyView?.clear()
                updateBatteryViews()
            }
        }
        body.addView(row().apply {
            addView(historyButton, weightedButtonParams())
            addView(button("Borrar gráfico") {
                historyView?.clear()
            }, weightedButtonParams())
        })
        historyView = BatteryHistoryView(this).apply {
            setBackground(roundedBackground(palette.card))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        historyContainer = column().apply {
            visibility = View.GONE
            addView(label("Registro en vivo · últimos 60 puntos", 12f, true))
            addView(label("Temperatura (naranja) · corriente (azul)", 11f, false))
            addView(historyView, LinearLayout.LayoutParams(-1, dp(180)))
        }
        body.addView(historyContainer)
        body.addView(label("Corriente y velocidad son estimaciones; algunos fabricantes no exponen esos datos.", 11f, false))
        updateBatteryViews()
        return scroll(body)
    }

    private fun updateBatteryViews() {
        val snapshot = BatterySnapshot.read(this, currentBatteryIntent)
        batteryLevelView?.text = snapshot.level.takeIf { it >= 0 }?.let { "$it%" } ?: "—%"
        batteryStatusView?.text = snapshot.status
        batteryGaugeView?.update(
            snapshot.level,
            palette.divider,
            when {
                snapshot.level in 0..15 -> palette.warning
                snapshot.status == "Cargando" -> palette.positive
                else -> palette.accent
            },
            palette.foreground
        )
        batteryUpdatedView?.text = "Actualizado ${java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date())}"
        val speed = if (snapshot.status == "Cargando") {
            snapshot.currentMilliamps?.let { current ->
                when {
                    kotlin.math.abs(current) < 500 -> "Lenta (estimada)"
                    kotlin.math.abs(current) < 1_800 -> "Normal (estimada)"
                    else -> "Rápida (estimada)"
                }
            } ?: "No expuesta"
        } else {
            when (snapshot.status) {
                "Completa" -> "Carga completa"
                "No está cargando" -> "No carga"
                "Descargando" -> "No aplica (descargando)"
                else -> "No disponible"
            }
        }
        batteryMetricViews["health"]?.text = snapshot.health
        batteryMetricViews["healthPercent"]?.apply {
            text = snapshot.healthPercent?.let { "$it%" } ?: "No expuesta"
            setTextColor(
                when {
                    snapshot.healthPercent == null -> palette.muted
                    snapshot.healthPercent < 70 -> palette.warning
                    else -> palette.positive
                }
            )
        }
        batteryMetricViews["cycles"]?.text = snapshot.cycleCount?.toString() ?: "No expuesto"
        batteryMetricViews["voltage"]?.text =
            snapshot.voltageVolts?.let { format(it, "%.2f V") } ?: "—"
        batteryMetricViews["temperature"]?.text =
            snapshot.temperatureCelsius?.let { format(it, "%.1f °C") } ?: "—"
        batteryMetricViews["current"]?.text =
            snapshot.currentMilliamps?.let { "$it mA" } ?: "—"
        batteryMetricViews["power"]?.text =
            snapshot.powerWatts?.let { format(it, "%.2f W") } ?: "—"
        batteryMetricViews["speed"]?.apply {
            text = speed
            setTextColor(when {
                speed.startsWith("Rápida") -> palette.positive
                speed.startsWith("Lenta") -> palette.warning
                else -> palette.foreground
            })
        }
        batteryMetricViews["technology"]?.text = snapshot.technology
        batteryAdviceView?.text = when {
            snapshot.temperatureCelsius != null && snapshot.temperatureCelsius >= 45f ->
                "Temperatura alta. Deja descansar el teléfono y evita cubrirlo mientras carga."
            snapshot.temperatureCelsius != null && snapshot.temperatureCelsius >= 40f ->
                "La batería está caliente. Si puedes, pausa tareas exigentes durante la carga."
            snapshot.healthPercent != null && snapshot.healthPercent < 70 ->
                "La capacidad máxima estimada es baja. Considera revisar la batería si notas poca autonomía."
            snapshot.level in 0..15 ->
                "Batería baja. Conecta el cargador cuando te resulte conveniente."
            snapshot.status == "Cargando" && speed.startsWith("Lenta") ->
                "Carga lenta estimada. Comprueba el cable y el adaptador si esperabas carga rápida."
            else -> "Temperatura y nivel dentro de un rango habitual."
        }
        if (isRecording) historyView?.addSample(snapshot.temperatureCelsius, snapshot.currentMilliamps)
    }

    private fun systemScreen(): View {
        val body = column()
        body.addView(sectionHeader("Sistema y memoria", "Resumen del dispositivo"))
        val info = SystemInfoReader.read(this)
        val storageUsed = info.totalStorageBytes - info.freeStorageBytes
        val ramUsed = info.totalRamBytes - info.availableRamBytes
        body.addView(card(column().apply {
            addView(label("ALMACENAMIENTO INTERNO", 11f, true).apply {
                setTextColor(palette.muted)
                setPadding(dp(12), dp(10), dp(12), 0)
            })
            addView(label("${formatBytes(storageUsed)} usados de ${formatBytes(info.totalStorageBytes)}", 15f, true))
            addView(progressBar(percent(storageUsed, info.totalStorageBytes)))
            addView(label("${formatBytes(info.freeStorageBytes)} disponibles", 12f, false))
        }))
        body.addView(card(column().apply {
            addView(label("MEMORIA RAM", 11f, true).apply {
                setTextColor(palette.muted)
                setPadding(dp(12), dp(10), dp(12), 0)
            })
            addView(label("${formatBytes(ramUsed)} usados de ${formatBytes(info.totalRamBytes)}", 15f, true))
            addView(progressBar(percent(ramUsed, info.totalRamBytes)))
            addView(label("${formatBytes(info.availableRamBytes)} disponibles", 12f, false))
        }))
        body.addView(sectionTitle("Datos técnicos"))
        body.addView(card(label(info.report, 14f, false)))
        body.addView(row().apply {
            addView(button("Copiar informe") {
                copyToClipboard("Informe del sistema", info.report)
            }, weightedButtonParams())
            addView(button("Compartir") {
                shareText("HardwarePulse · Informe del sistema", info.report)
            }, weightedButtonParams())
        })
        body.addView(button("Actualizar datos") {
            render()
        })
        body.addView(label("Las frecuencias dependen del fabricante. Android no expone el uso global de CPU a apps normales.", 11f, false))
        return scroll(body)
    }

    private fun sensorsScreen(): View {
        val body = column()
        availableSensors = sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty()
        body.addView(sectionHeader("Sensores", "Lecturas en vivo · ${availableSensors.size} disponibles"))
        hasRotationVectorSensor = availableSensors.any { it.type == Sensor.TYPE_ROTATION_VECTOR }
        hasAccelMagOrientationSensors =
            availableSensors.any { it.type == Sensor.TYPE_ACCELEROMETER } &&
                availableSensors.any { it.type == Sensor.TYPE_MAGNETIC_FIELD }
        val hasGyroscope = availableSensors.any { it.type == Sensor.TYPE_GYROSCOPE }
        sensor3dView = Sensor3DView(this).apply {
            setSensorsAvailable(
                hasRotationVectorSensor || hasAccelMagOrientationSensors || hasGyroscope
            )
            setBackground(roundedBackground(palette.card))
        }
        sensorOrientationText = label("Esperando datos de orientación…", 12f, false)
        body.addView(card(column().apply {
            addView(label("ORIENTACIÓN 3D", 11f, true).apply {
                setTextColor(palette.accent)
                setPadding(dp(12), dp(10), dp(12), dp(2))
            })
            addView(sensor3dView, LinearLayout.LayoutParams(-1, dp(210)))
            addView(sensorOrientationText)
            addView(label("Inclina o gira el teléfono. Toca el cubo para recentrar.", 11f, false))
        }))
        sensor3dView?.setOnClickListener {
            hasOrientationReference = false
            sensorOrientationText?.text = "Recentrando modelo…"
        }
        sensorCountView = label("", 12f, true).apply {
            setTextColor(palette.accent)
        }
        body.addView(sensorCountView)
        val search = EditText(this).apply {
            hint = "Buscar sensor o fabricante"
            textSize = 14f
            setSingleLine(true)
            setTextColor(palette.foreground)
            setHintTextColor(palette.muted)
            background = roundedBackground(palette.card)
            setPadding(dp(14), dp(4), dp(14), dp(4))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderSensorList(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        body.addView(search, LinearLayout.LayoutParams(-1, dp(52)).apply {
            bottomMargin = dp(8)
        })
        sensorListContainer = column()
        body.addView(sensorListContainer)
        renderSensorList("")

        body.addView(sectionTitle("Pruebas rápidas"))
        body.addView(button("Probar altavoz") { playSoundTest() })
        body.addView(button("Probar vibración") { vibrateTest() })
        body.addView(button("Probar linterna") { requestTorchToggle() })
        torchStatus = label(torchMessage(), 12f, false)
        body.addView(torchStatus)
        body.addView(button("Probar pantalla (color sólido)") { startScreenTest() })
        return scroll(body)
    }

    private fun renderSensorList(query: String) {
        val container = sensorListContainer ?: return
        container.removeAllViews()
        sensorValueViews.clear()
        val filtered = availableSensors.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.vendor.contains(query, ignoreCase = true) ||
                sensorTypeName(it.type).contains(query, ignoreCase = true)
        }
        sensorCountView?.text = "${filtered.size} de ${availableSensors.size} sensores"
        if (filtered.isEmpty()) {
            container.addView(card(label("No hay sensores que coincidan.", 14f, false)))
            return
        }
        filtered.forEach { sensor ->
            val value = label("Esperando lectura…", 17f, true)
            sensorValueViews[sensor] = value
            container.addView(card(column().apply {
                addView(label(sensorTypeName(sensor.type).uppercase(Locale.getDefault()), 10f, true).apply {
                    setTextColor(palette.accent)
                    setPadding(dp(12), dp(10), dp(12), 0)
                })
                addView(label(sensor.name, 14f, true).apply {
                    setPadding(dp(12), dp(5), dp(12), 0)
                })
                addView(value.apply {
                    setPadding(dp(12), dp(4), dp(12), dp(2))
                })
                addView(label("${sensor.vendor} · máx. ${format(sensor.maximumRange, "%.2f")}", 11f, false).apply {
                    setPadding(dp(12), 0, dp(12), dp(10))
                })
            }))
        }
    }

    private fun privacyScreen(): View {
        val body = column()
        body.addView(sectionHeader("Enlaces privados", "Limpia rastreadores antes de compartir"))
        body.addView(label("Elimina parámetros habituales como utm_*, fbclid y gclid. El resto del texto se conserva.", 13f, false))
        sharedTextField = EditText(this).apply {
            setText(sharedText)
            textSize = 14f
            setTextColor(palette.foreground)
            setHintTextColor(palette.muted)
            hint = "Pega o comparte aquí un enlace"
            minLines = 3
            gravity = Gravity.TOP
            background = roundedBackground(palette.card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        body.addView(sharedTextField, LinearLayout.LayoutParams(-1, dp(132)).apply {
            bottomMargin = dp(8)
        })
        body.addView(button("Limpiar y copiar") {
            val cleaned = cleanedShareText()
            sharedTextField?.setText(cleaned)
            copyToClipboard("Enlace limpio", cleaned)
            shareStatus?.text = "Texto limpio copiado al portapapeles."
        })
        body.addView(button("Compartir enlace limpio") {
            val cleaned = cleanedShareText()
            sharedTextField?.setText(cleaned)
            shareText("Enlace limpio", cleaned)
        })
        body.addView(button("Vaciar") {
            sharedText = ""
            sharedTextField?.setText("")
            shareStatus?.text = "Campo vacío."
        })
        shareStatus = label("", 13f, false)
        body.addView(shareStatus)
        body.addView(label("También puedes elegir HardwarePulse desde el menú Compartir de otra aplicación.", 11f, false))
        return scroll(body)
    }

    private fun syncActiveScreen() {
        if (!resumed) return
        mainHandler.removeCallbacks(batteryPoll)
        if (screen == Screen.BATTERY) {
            updateBatteryViews()
            mainHandler.postDelayed(batteryPoll, 2_000)
        }
        if (screen == Screen.SENSORS) {
            hasAcceleration = false
            hasMagneticField = false
            lastGyroscopeTimestamp = 0L
            gyroYaw = 0f
            gyroPitch = 0f
            gyroRoll = 0f
            hasOrientationReference = false
            sensorOrientationText?.text = "Esperando datos de orientación…"
            sensorManager?.getSensorList(Sensor.TYPE_ALL)?.forEach {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } else {
            sensorManager?.unregisterListener(this)
        }
    }

    private fun update3dOrientation(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> if (hasRotationVectorSensor) {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                publishOrientation()
            }
            Sensor.TYPE_ACCELEROMETER -> if (!hasRotationVectorSensor && hasAccelMagOrientationSensors) {
                event.values.copyInto(accelerationValues, endIndex = accelerationValues.size)
                hasAcceleration = true
                updateOrientationFromGravityAndNorth()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> if (!hasRotationVectorSensor && hasAccelMagOrientationSensors) {
                event.values.copyInto(magneticValues, endIndex = magneticValues.size)
                hasMagneticField = true
                updateOrientationFromGravityAndNorth()
            }
            Sensor.TYPE_GYROSCOPE -> if (!hasRotationVectorSensor && !hasAccelMagOrientationSensors) {
                updateGyroscopeOrientation(event)
            }
        }
    }

    private fun updateGyroscopeOrientation(event: SensorEvent) {
        val previousTimestamp = lastGyroscopeTimestamp
        lastGyroscopeTimestamp = event.timestamp
        if (previousTimestamp == 0L) return
        val deltaSeconds = (event.timestamp - previousTimestamp) / 1_000_000_000f
        if (deltaSeconds !in 0f..0.2f) return

        gyroRoll += event.values[0] * deltaSeconds
        gyroPitch += event.values[1] * deltaSeconds
        gyroYaw += event.values[2] * deltaSeconds
        displayOrientation(gyroYaw, gyroPitch, gyroRoll)
    }

    private fun updateOrientationFromGravityAndNorth() {
        if (!hasAcceleration || !hasMagneticField) return
        if (SensorManager.getRotationMatrix(
                rotationMatrix,
                inclinationMatrix,
                accelerationValues,
                magneticValues
            )
        ) {
            publishOrientation()
        }
    }

    private fun publishOrientation() {
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        displayOrientation(orientationAngles[0], orientationAngles[1], orientationAngles[2])
    }

    private fun displayOrientation(azimuth: Float, pitch: Float, roll: Float) {
        if (!hasOrientationReference) {
            referenceYaw = azimuth
            referencePitch = pitch
            referenceRoll = roll
            hasOrientationReference = true
        }
        val relativeYaw = normalizeAngle(azimuth - referenceYaw)
        val relativePitch = normalizeAngle(pitch - referencePitch)
        val relativeRoll = normalizeAngle(roll - referenceRoll)
        sensor3dView?.setOrientation(relativeYaw, relativePitch, relativeRoll)
        sensorOrientationText?.text = String.format(
            Locale.getDefault(),
            "Giro %.0f°  ·  Inclinación %.0f°  ·  Rotación %.0f°",
            Math.toDegrees(relativeYaw.toDouble()),
            Math.toDegrees(relativePitch.toDouble()),
            Math.toDegrees(relativeRoll.toDouble())
        )
    }

    private fun normalizeAngle(angle: Float): Float {
        var normalized = angle
        val pi = Math.PI.toFloat()
        while (normalized > pi) normalized -= 2f * pi
        while (normalized < -pi) normalized += 2f * pi
        return normalized
    }

    private fun playSoundTest() {
        toneGenerator?.release()
        toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 75).also {
            it.startTone(ToneGenerator.TONE_PROP_BEEP, 500)
        }
    }

    private fun vibrateTest() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        if (!vibrator.hasVibrator()) {
            Toast.makeText(this, "No hay vibrador disponible.", Toast.LENGTH_SHORT).show()
            return
        }
        vibrator.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun requestTorchToggle() {
        if (torchEnabled) {
            setTorch(false)
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            return
        }
        setTorch(true)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) setTorch(true)
            else torchStatus?.text = "Permiso de cámara denegado; no se puede probar la linterna."
        }
    }

    private fun setTorch(enabled: Boolean) {
        if (!enabled && !torchEnabled) return
        val manager = getSystemService(CameraManager::class.java)
        try {
            val cameraId = torchCameraId ?: manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }?.also { torchCameraId = it }
            if (cameraId == null) {
                torchStatus?.text = "No hay linterna disponible en este dispositivo."
                return
            }
            manager.setTorchMode(cameraId, enabled)
            torchEnabled = enabled
            torchStatus?.text = torchMessage()
        } catch (error: CameraAccessException) {
            torchEnabled = false
            torchStatus?.text = "No se pudo acceder a la linterna: ${error.message ?: "error de cámara"}"
        } catch (error: SecurityException) {
            torchEnabled = false
            torchStatus?.text = "El sistema no concedió acceso a la linterna."
        }
    }

    private fun torchMessage(): String = if (torchEnabled) "Linterna encendida · pulsa el botón para apagarla."
    else "La linterna se apaga al salir de esta pantalla."

    private fun startScreenTest() {
        screenTest = true
        testColorIndex = 0
        Toast.makeText(this, "Toca la pantalla para cambiar de color · Atrás para salir", Toast.LENGTH_LONG).show()
        val testView = View(this).apply {
            setBackgroundColor(testColors[testColorIndex])
            setOnClickListener {
                testColorIndex = (testColorIndex + 1) % testColors.size
                setBackgroundColor(testColors[testColorIndex])
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
        setContentView(testView)
    }

    private fun exitScreenTest() {
        screenTest = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        setContentView(root)
        render()
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    private fun scroll(content: View) = ScrollView(this).apply {
        isFillViewport = true
        addView(content)
    }

    private fun sectionHeader(title: String, subtitle: String) = column().apply {
        addView(sectionTitle(title))
        addView(label(subtitle, 12f, false).apply {
            setPadding(0, 0, 0, dp(10))
        })
    }

    private fun sectionTitle(title: String) = label(title, 19f, true).apply {
        setPadding(0, dp(14), 0, dp(3))
    }

    private fun label(textValue: String, size: Float, bold: Boolean) = TextView(this).apply {
        text = textValue
        textSize = size
        setTextColor(if (size <= 12f && !bold) palette.muted else palette.foreground)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun card(content: View, color: Int = palette.card) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = roundedBackground(color)
        addView(content)
        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(10)
        layoutParams = params
    }

    private fun metricTile(key: String, title: String): View {
        val value = label("—", 18f, true).apply {
            setPadding(dp(11), dp(4), dp(11), dp(11))
        }
        batteryMetricViews[key] = value
        return card(column().apply {
            addView(label(title, 10f, true).apply {
                setTextColor(palette.muted)
                setPadding(dp(11), dp(10), dp(11), 0)
            })
            addView(value)
        })
    }

    private fun metricParams() = LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 13f
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(palette.accent)
        minHeight = dp(44)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        setOnClickListener { action() }
    }

    private fun weightedButtonParams() = LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun roundedBackground(color: Int, radiusDp: Float = 18f) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(color)
        }

    private fun progressBar(progress: Int) = ProgressBar(
        this,
        null,
        android.R.attr.progressBarStyleHorizontal
    ).apply {
        max = 100
        this.progress = progress
        progressTintList = ColorStateList.valueOf(palette.accent)
        progressBackgroundTintList = ColorStateList.valueOf(palette.divider)
        minimumHeight = dp(8)
        setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    private fun percent(part: Long, whole: Long): Int =
        if (whole <= 0L) 0 else ((part.coerceAtLeast(0L) * 100L) / whole).toInt().coerceIn(0, 100)

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.getDefault(), "%.1f GB", bytes / 1_000_000_000.0)

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "Copiado al portapapeles", Toast.LENGTH_SHORT).show()
    }

    private fun shareText(title: String, text: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(shareIntent, title))
    }

    private fun cleanedShareText(): String =
        LinkCleaner.cleanSharedText(sharedTextField?.text?.toString().orEmpty())

    private fun sensorTypeName(type: Int): String = when (type) {
        Sensor.TYPE_ACCELEROMETER -> "Acelerómetro"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "Temperatura ambiente"
        Sensor.TYPE_GRAVITY -> "Gravedad"
        Sensor.TYPE_GYROSCOPE -> "Giroscopio"
        Sensor.TYPE_LIGHT -> "Luz ambiental"
        Sensor.TYPE_LINEAR_ACCELERATION -> "Aceleración lineal"
        Sensor.TYPE_MAGNETIC_FIELD -> "Campo magnético"
        Sensor.TYPE_PRESSURE -> "Presión"
        Sensor.TYPE_PROXIMITY -> "Proximidad"
        Sensor.TYPE_RELATIVE_HUMIDITY -> "Humedad relativa"
        Sensor.TYPE_ROTATION_VECTOR -> "Vector de rotación"
        Sensor.TYPE_STEP_COUNTER -> "Contador de pasos"
        Sensor.TYPE_STEP_DETECTOR -> "Detector de pasos"
        else -> "Sensor tipo $type"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun format(value: Float, pattern: String): String =
        String.format(Locale.getDefault(), pattern, value)

    private val palette: Palette
        get() {
            val night = (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            return if (night) {
                Palette(
                    background = 0xFF10131A.toInt(),
                    card = 0xFF191E27.toInt(),
                    cardSecondary = 0xFF202A3A.toInt(),
                    foreground = 0xFFF4F6FA.toInt(),
                    muted = 0xFFAAB2C0.toInt(),
                    accent = 0xFF82A2FF.toInt(),
                    accentSoft = 0xFF253451.toInt(),
                    divider = 0xFF303541.toInt(),
                    positive = 0xFF63D6A4.toInt(),
                    warning = 0xFFFFC46B.toInt()
                )
            } else {
                Palette(
                    background = 0xFFF3F5FA.toInt(),
                    card = Color.WHITE,
                    cardSecondary = 0xFFE7EDFF.toInt(),
                    foreground = 0xFF171A21.toInt(),
                    muted = 0xFF606977.toInt(),
                    accent = 0xFF315EDC.toInt(),
                    accentSoft = 0xFFE3EAFF.toInt(),
                    divider = 0xFFDCE1EA.toInt(),
                    positive = 0xFF14866D.toInt(),
                    warning = 0xFFA86800.toInt()
                )
            }
        }

    private data class Palette(
        val background: Int,
        val card: Int,
        val cardSecondary: Int,
        val foreground: Int,
        val muted: Int,
        val accent: Int,
        val accentSoft: Int,
        val divider: Int,
        val positive: Int,
        val warning: Int
    )

    companion object {
        private const val REQUEST_CAMERA = 41
        private const val STATE_SCREEN = "screen"
        private const val STATE_SHARED_TEXT = "shared_text"
    }
}
