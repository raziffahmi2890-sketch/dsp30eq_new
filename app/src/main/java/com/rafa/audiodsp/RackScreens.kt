package com.rafa.audiodsp

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

@Composable
fun Rack1EqScreen(
    state: UiState,
    onPreampChange: (Float) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    onBandReset: (Int) -> Unit,
    onPaintRange: (Int, Float, Int, Float) -> Unit,
    onResetFlat: () -> Unit,
    onBypassToggle: () -> Unit,
    onCurveModeChange: (CurveMode) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (state.eqBypass) ConsolePalette.TextDim else ConsolePalette.Cyan
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PreampPanel(state, onPreampChange, Modifier.fillMaxWidth())
                EqControlPanel(state, onResetFlat, onBypassToggle, onCurveModeChange, Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PreampPanel(state, onPreampChange, Modifier.weight(1.2f))
                EqControlPanel(state, onResetFlat, onBypassToggle, onCurveModeChange, Modifier.weight(1f))
            }
        }

        ConsolePanelCard(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            borderColor = accent.copy(alpha = 0.6f),
            topColor = Color(0xFF0F1820),
            bottomColor = Color(0xFF080C12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "30-BAND ISO EQ · 25 Hz — 20 kHz",
                    color = accent,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = if (state.curveMode == CurveMode.ANALOG_FADER) {
                        "Geser horizontal · double-tap knob = 0 dB"
                    } else {
                        "Gambar kurva dengan jari"
                    },
                    color = ConsolePalette.TextDim,
                    fontSize = 7.5.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.curveMode == CurveMode.ANALOG_FADER) {
                val scrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    for (index in 0 until Frequencies.BAND_COUNT) {
                        val gain = state.eqGains.getOrElse(index) { 0f }
                        AnalogFader(
                            valueDb = gain,
                            frequencyLabel = Frequencies.label(index),
                            accent = accent,
                            onValueChange = { onBandChange(index, it) },
                            onReset = { onBandReset(index) },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                }
            } else {
                TouchCurveEditor(
                    gains = state.eqGains,
                    accent = accent,
                    onPaintRange = onPaintRange,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PreampPanel(
    state: UiState,
    onPreampChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    ConsolePanelCard(
        modifier = modifier,
        borderColor = ConsolePalette.Gold.copy(alpha = 0.65f)
    ) {
        PanelHeading(number = "01", title = "PRE-AMP GAIN", accent = ConsolePalette.Gold)
        ConsoleSlider(
            label = "INPUT / PRE-AMP",
            value = state.preampDb,
            valueRange = PREAMP_MIN_DB..PREAMP_MAX_DB,
            step = 0.5f,
            accent = ConsolePalette.Gold,
            valueText = String.format(Locale.US, "%+.1f dB", state.preampDb),
            onValueChange = onPreampChange,
            enabled = !state.eqBypass
        )
        Text(
            text = "Pre-amp dipetakan ke input gain DynamicsProcessing (sesi 0).",
            color = ConsolePalette.TextDim,
            fontSize = 7.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 2
        )
    }
}

@Composable
private fun EqControlPanel(
    state: UiState,
    onResetFlat: () -> Unit,
    onBypassToggle: () -> Unit,
    onCurveModeChange: (CurveMode) -> Unit,
    modifier: Modifier = Modifier
) {
    ConsolePanelCard(
        modifier = modifier,
        borderColor = ConsolePalette.Cyan.copy(alpha = 0.65f),
        topColor = Color(0xFF101C24),
        bottomColor = Color(0xFF0A1016)
    ) {
        PanelHeading(number = "02", title = "RACK CONTROL", accent = ConsolePalette.Cyan)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TogglePill(
                text = if (state.eqBypass) "EQ BYPASS" else "EQ ACTIVE",
                active = !state.eqBypass,
                accent = ConsolePalette.Cyan,
                onClick = onBypassToggle,
                showDot = true
            )
            ConsoleActionButton(
                text = "RESET FLAT",
                accent = ConsolePalette.Pink,
                onClick = onResetFlat,
                modifier = Modifier.height(28.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurveMode.entries.forEach { mode ->
                TogglePill(
                    text = mode.label,
                    active = state.curveMode == mode,
                    accent = ConsolePalette.Gold,
                    onClick = { onCurveModeChange(mode) }
                )
            }
        }
    }
}

@Composable
fun Rack2DynamicsScreen(
    state: UiState,
    onUpdateMbc: ((MbcSettings) -> MbcSettings) -> Unit,
    onUpdateLimiter: ((LimiterSettings) -> LimiterSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val mbc = state.mbc
        val limiter = state.limiter
        ConsolePanelCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = ConsolePalette.Cyan.copy(alpha = 0.7f),
            topColor = Color(0xFF0F1C26),
            bottomColor = Color(0xFF080E14)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelHeading(number = "01", title = "MULTI-BAND COMPRESSOR", accent = ConsolePalette.Cyan, modifier = Modifier.weight(1f))
                TogglePill(
                    text = if (mbc.enabled) "MBC ON" else "MBC OFF",
                    active = mbc.enabled,
                    accent = ConsolePalette.Cyan,
                    onClick = { onUpdateMbc { it.copy(enabled = !it.enabled) } },
                    showDot = true
                )
            }
            Text(
                text = if (state.output.mbcAvailable) {
                    "Terhubung ke DynamicsProcessing.Mbc (5 band, sesi 0)."
                } else {
                    "MBC tidak didukung konfigurasi hardware; kontrol tetap disimpan."
                },
                color = if (state.output.mbcAvailable) ConsolePalette.TextDim else ConsolePalette.Red,
                fontSize = 7.5.sp,
                fontFamily = FontFamily.Monospace
            )
            ConsoleSlider(
                label = "THRESHOLD",
                value = mbc.thresholdDb,
                valueRange = -60f..0f,
                step = 1f,
                accent = ConsolePalette.Cyan,
                valueText = String.format(Locale.US, "%.0f dB", mbc.thresholdDb),
                onValueChange = { value -> onUpdateMbc { it.copy(thresholdDb = value) } },
                enabled = mbc.enabled
            )
            ConsoleSlider(
                label = "RATIO",
                value = mbc.ratio,
                valueRange = 1f..20f,
                step = 0.5f,
                accent = ConsolePalette.Cyan,
                valueText = String.format(Locale.US, "%.1f : 1", mbc.ratio),
                onValueChange = { value -> onUpdateMbc { it.copy(ratio = value) } },
                enabled = mbc.enabled
            )
            ConsoleSlider(
                label = "ATTACK",
                value = mbc.attackMs,
                valueRange = 0.1f..200f,
                step = 1f,
                accent = ConsolePalette.Cyan,
                valueText = String.format(Locale.US, "%.0f ms", mbc.attackMs),
                onValueChange = { value -> onUpdateMbc { it.copy(attackMs = value) } },
                enabled = mbc.enabled
            )
            ConsoleSlider(
                label = "RELEASE",
                value = mbc.releaseMs,
                valueRange = 5f..2000f,
                step = 5f,
                accent = ConsolePalette.Cyan,
                valueText = String.format(Locale.US, "%.0f ms", mbc.releaseMs),
                onValueChange = { value -> onUpdateMbc { it.copy(releaseMs = value) } },
                enabled = mbc.enabled
            )
            ConsoleSlider(
                label = "KNEE",
                value = mbc.kneeDb,
                valueRange = 0f..30f,
                step = 1f,
                accent = ConsolePalette.Cyan,
                valueText = String.format(Locale.US, "%.0f dB", mbc.kneeDb),
                onValueChange = { value -> onUpdateMbc { it.copy(kneeDb = value) } },
                enabled = mbc.enabled
            )
        }

        ConsolePanelCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = ConsolePalette.Pink.copy(alpha = 0.7f),
            topColor = Color(0xFF24141C),
            bottomColor = Color(0xFF120A10)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelHeading(number = "02", title = "MASTER LIMITER", accent = ConsolePalette.Pink, modifier = Modifier.weight(1f))
                TogglePill(
                    text = if (limiter.enabled) "LIMITER ON" else "LIMITER OFF",
                    active = limiter.enabled,
                    accent = ConsolePalette.Pink,
                    onClick = { onUpdateLimiter { it.copy(enabled = !it.enabled) } },
                    showDot = true
                )
            }
            Text(
                text = if (state.output.limiterAvailable) {
                    "Anti-clipping output global terhubung ke DynamicsProcessing.Limiter."
                } else {
                    "Limiter tidak tersedia pada perangkat ini."
                },
                color = if (state.output.limiterAvailable) ConsolePalette.TextDim else ConsolePalette.Red,
                fontSize = 7.5.sp,
                fontFamily = FontFamily.Monospace
            )
            ConsoleSlider(
                label = "CEILING / THRESHOLD",
                value = limiter.thresholdDb,
                valueRange = -20f..0f,
                step = 0.5f,
                accent = ConsolePalette.Pink,
                valueText = String.format(Locale.US, "%.1f dB", limiter.thresholdDb),
                onValueChange = { value -> onUpdateLimiter { it.copy(thresholdDb = value) } },
                enabled = limiter.enabled
            )
            ConsoleSlider(
                label = "RATIO",
                value = limiter.ratio,
                valueRange = 1f..20f,
                step = 0.5f,
                accent = ConsolePalette.Pink,
                valueText = String.format(Locale.US, "%.1f : 1", limiter.ratio),
                onValueChange = { value -> onUpdateLimiter { it.copy(ratio = value) } },
                enabled = limiter.enabled
            )
            ConsoleSlider(
                label = "ATTACK",
                value = limiter.attackMs,
                valueRange = 0.1f..100f,
                step = 0.5f,
                accent = ConsolePalette.Pink,
                valueText = String.format(Locale.US, "%.1f ms", limiter.attackMs),
                onValueChange = { value -> onUpdateLimiter { it.copy(attackMs = value) } },
                enabled = limiter.enabled
            )
            ConsoleSlider(
                label = "RELEASE",
                value = limiter.releaseMs,
                valueRange = 5f..1000f,
                step = 5f,
                accent = ConsolePalette.Pink,
                valueText = String.format(Locale.US, "%.0f ms", limiter.releaseMs),
                onValueChange = { value -> onUpdateLimiter { it.copy(releaseMs = value) } },
                enabled = limiter.enabled
            )
        }
    }
}

@Composable
fun Rack3FxScreen(
    state: UiState,
    onUpdateFx: ((FxSettings) -> FxSettings) -> Unit,
    onBypassToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fx = state.fx
    val active = !fx.bypass
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ConsolePanelCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = ConsolePalette.Gold.copy(alpha = 0.75f),
            topColor = Color(0xFF1E1A16),
            bottomColor = Color(0xFF0E0C0A)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelHeading(number = "01", title = "BASS BOOST & VIRTUALIZER", accent = ConsolePalette.Gold, modifier = Modifier.weight(1f))
                TogglePill(
                    text = if (active) "FX ACTIVE" else "FX BYPASS",
                    active = active,
                    accent = ConsolePalette.Gold,
                    onClick = onBypassToggle,
                    showDot = true
                )
            }
            ConsoleSlider(
                label = "SUB-BASS / BASS BOOST",
                value = fx.bassBoost,
                valueRange = 0f..1000f,
                step = 10f,
                accent = ConsolePalette.Gold,
                valueText = "${fx.bassBoost.toInt()} / 1000",
                onValueChange = { value -> onUpdateFx { it.copy(bassBoost = value) } },
                enabled = active
            )
            Text(
                text = if (state.output.bassBoostAvailable) {
                    "Efek BassBoost global aktif untuk penguatan sub-bass."
                } else {
                    "BassBoost hardware tidak tersedia; gunakan bass boost via EQ."
                },
                color = if (state.output.bassBoostAvailable) ConsolePalette.TextDim else ConsolePalette.Gold,
                fontSize = 7.5.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(2.dp))
            ConsoleSlider(
                label = "STEREOSCOPIC WIDENING / SURROUND",
                value = fx.virtualizer,
                valueRange = 0f..1000f,
                step = 10f,
                accent = ConsolePalette.Cyan,
                valueText = "${fx.virtualizer.toInt()} / 1000",
                onValueChange = { value -> onUpdateFx { it.copy(virtualizer = value) } },
                enabled = active
            )
            Text(
                text = if (state.output.virtualizerAvailable) {
                    "Virtualizer global melebarkan panggung suara (stereo widening)."
                } else {
                    "Virtualizer hardware tidak tersedia pada perangkat ini."
                },
                color = if (state.output.virtualizerAvailable) ConsolePalette.TextDim else ConsolePalette.Gold,
                fontSize = 7.5.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        ConsolePanelCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = ConsolePalette.Cyan.copy(alpha = 0.65f),
            topColor = Color(0xFF101C24),
            bottomColor = Color(0xFF080E14)
        ) {
            PanelHeading(number = "02", title = "L/R BALANCE", accent = ConsolePalette.Cyan)
            ConsoleSlider(
                label = "KESEIMBANGAN KANAL",
                value = fx.balance,
                valueRange = -100f..100f,
                step = 1f,
                accent = ConsolePalette.Cyan,
                valueText = when {
                    abs(fx.balance) < 0.5f -> "CENTER"
                    fx.balance > 0f -> "R ${fx.balance.toInt()}"
                    else -> "L ${(-fx.balance).toInt()}"
                },
                onValueChange = { value -> onUpdateFx { it.copy(balance = value) } },
                enabled = active
            )
            Text(
                text = "Balance diterapkan sebagai trim input gain kanal L/R (±6 dB).",
                color = ConsolePalette.TextDim,
                fontSize = 7.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 2
            )
        }
    }
}

@Composable
fun Rack4PresetScreen(
    state: UiState,
    viewModel: DspViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pendingExportJson by remember { mutableStateOf<String?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val json = pendingExportJson ?: viewModel.exportConfigJson()
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Output stream tidak tersedia")
            }.isSuccess
            viewModel.reportStatus(
                if (ok) "Konfigurasi berhasil diekspor ke JSON" else "Gagal mengekspor JSON",
                isError = !ok
            )
        }
        pendingExportJson = null
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text == null || !viewModel.importConfigJson(text)) {
                viewModel.reportStatus("File JSON tidak valid atau tidak dapat dibaca", isError = true)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PresetManagerPanel(
            state = state,
            onApplyPreset = { viewModel.applyPreset(it) },
            onPresetNameChange = { viewModel.setPresetName(it) },
            onSavePreset = { viewModel.saveCurrentPreset() },
            onDeleteSelected = { viewModel.deleteSelectedPreset() },
            onExportJson = {
                val name = state.presetName.trim()
                    .ifEmpty { "rafadsp-config" }
                    .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                pendingExportJson = viewModel.exportConfigJson()
                createDocumentLauncher.launch("$name.json")
            },
            onImportJson = {
                openDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            modifier = Modifier.fillMaxWidth()
        )
        DeviceProfilePanel(
            state = state,
            onSaveCurrent = { viewModel.saveCurrentToActiveDevice() },
            onLoadProfile = { viewModel.loadProfileForDevice(it) },
            onToggleAutoSwitch = { viewModel.setAutoSwitchProfiles(it) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun Rack5AnalyzerScreen(
    state: UiState,
    viewModel: DspViewModel,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            viewModel.startSpectrum()
        } else {
            viewModel.reportStatus("Izin RECORD_AUDIO ditolak; spectrum analyzer tidak aktif", isError = true)
        }
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            viewModel.startSpectrum()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!hasPermission) {
            ConsolePanelCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = ConsolePalette.Gold.copy(alpha = 0.8f)
            ) {
                PanelHeading(number = "01", title = "IZIN ANALYZER", accent = ConsolePalette.Gold)
                Text(
                    text = "Visualizer API membutuhkan izin RECORD_AUDIO untuk membaca spektrum output global.",
                    color = ConsolePalette.TextMuted,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                ConsoleActionButton(
                    text = "IZINKAN RECORD_AUDIO",
                    accent = ConsolePalette.Gold,
                    onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
            }
        }

        val spectrum = state.spectrum
        if (spectrum.error != null) {
            StatusBanner(spectrum.error, isError = true)
        }

        ConsolePanelCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = ConsolePalette.Cyan.copy(alpha = 0.75f),
            topColor = Color(0xFF0D1A22),
            bottomColor = Color(0xFF070C12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelHeading(number = "01", title = "REAL-TIME SPECTRUM ANALYZER", accent = ConsolePalette.Cyan, modifier = Modifier.weight(1f))
                Text(
                    text = if (spectrum.isActive) "LIVE" else "IDLE",
                    color = if (spectrum.isActive) ConsolePalette.Green else ConsolePalette.TextDim,
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
            SpectrumGraph(
                bands = spectrum.bands,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 150.dp else 180.dp)
            )
            VuMeter(
                level = spectrum.level,
                peak = spectrum.peak,
                modifier = Modifier.fillMaxWidth()
            )
        }

        OutputInfoCard(state = state, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SpectrumGraph(
    bands: List<Float>,
    modifier: Modifier = Modifier
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
    }
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF070B12), Color(0xFF04070C))))
            .border(1.dp, Color(0xFF223142), RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        val w = size.width
        val h = size.height
        val labelHeight = 12.dp.toPx()
        val plotBottom = (h - labelHeight).coerceAtLeast(1f)
        val barCount = Frequencies.BAND_COUNT
        val gap = 2.dp.toPx()
        val barWidth = ((w - gap * (barCount - 1)) / barCount).coerceAtLeast(1f)

        for (i in 0..3) {
            val y = plotBottom * i / 3f
            drawLine(
                color = Color(0xFF1A2634),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
        }
        for (index in 0 until barCount) {
            val magnitude = bands.getOrElse(index) { 0f }.coerceIn(0f, 1f)
            val barHeight = max(magnitude * plotBottom, if (magnitude > 0.01f) 2.dp.toPx() else 0f)
            val left = index * (barWidth + gap)
            val top = plotBottom - barHeight
            val color = if (magnitude > 0.82f) {
                lerp(ConsolePalette.Gold, ConsolePalette.Red, (magnitude - 0.82f) / 0.18f)
            } else {
                lerp(Color(0xFF1A7F8C), ConsolePalette.Cyan, magnitude / 0.82f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth * 0.25f, barWidth * 0.25f)
            )
            drawRoundRect(
                color = color.copy(alpha = 0.18f),
                topLeft = Offset(left, 0f),
                size = Size(barWidth, plotBottom),
                cornerRadius = CornerRadius(barWidth * 0.25f, barWidth * 0.25f)
            )
        }
        labelPaint.textSize = 6.5.sp.toPx()
        labelPaint.color = Color(0xFF8EA2B8).toArgb()
        val nativeCanvas = drawContext.canvas.nativeCanvas
        for (index in listOf(0, 5, 10, 14, 17, 20, 23, 26, 29)) {
            val center = (index + 0.5f) / barCount * w
            nativeCanvas.drawText(Frequencies.label(index), center, h - 1.dp.toPx(), labelPaint)
        }
    }
}

@Composable
private fun VuMeter(
    level: Float,
    peak: Float,
    modifier: Modifier = Modifier
) {
    val safeLevel = level.coerceIn(0f, 1f)
    val safePeak = peak.coerceIn(0f, 1f)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "VU METER",
                color = ConsolePalette.TextMuted,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "LEVEL ${toDbString(safeLevel)} · PEAK ${toDbString(safePeak)}",
                color = ConsolePalette.CyanSoft,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF0A0E15))
                .border(1.dp, Color(0xFF263242), RoundedCornerShape(4.dp))
        ) {
            val w = size.width
            val h = size.height
            val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF2EE879),
                        Color(0xFFB8F36A),
                        ConsolePalette.Gold,
                        ConsolePalette.Red
                    )
                ),
                topLeft = Offset(0f, 0f),
                size = Size(w * safeLevel, h),
                cornerRadius = radius
            )
            val peakX = (w * safePeak).coerceIn(2.dp.toPx(), w - 2.dp.toPx())
            drawLine(
                color = Color.White,
                start = Offset(peakX, 0f),
                end = Offset(peakX, h),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

private fun toDbString(linear: Float): String {
    if (linear <= 0.0001f) return "-∞ dB"
    val db = 20f * log10(linear)
    return String.format(Locale.US, "%.1f dB", db)
}

@Composable
private fun OutputInfoCard(
    state: UiState,
    modifier: Modifier = Modifier
) {
    val info = state.output
    ConsolePanelCard(
        modifier = modifier,
        borderColor = ConsolePalette.Gold.copy(alpha = 0.65f),
        topColor = Color(0xFF1A1814),
        bottomColor = Color(0xFF0C0B09)
    ) {
        PanelHeading(number = "02", title = "OUTPUT INFO", accent = ConsolePalette.Gold)
        InfoRow("SAMPLE RATE", "${info.sampleRate} Hz")
        InfoRow("BIT DEPTH", "${info.bitDepth}-bit PCM")
        InfoRow("FRAMES / BUFFER", "${info.framesPerBuffer} frames")
        InfoRow("PERANGKAT AKTIF", "${info.deviceName} (${info.deviceType.label})")
        InfoRow(
            "HARDWARE EQ BANDS",
            if (info.eqBandsAvailable > 0) {
                "${info.eqBandsAvailable} / ${info.eqBandsRequested} band" +
                    if (info.eqBandsAvailable < info.eqBandsRequested) " (fallback aman)" else ""
            } else {
                "Tidak tersedia"
            },
            highlight = info.eqBandsAvailable >= info.eqBandsRequested
        )
        InfoRow("MBC", if (info.mbcAvailable) "Didukung" else "Tidak tersedia")
        InfoRow("LIMITER", if (info.limiterAvailable) "Didukung" else "Tidak tersedia")
        InfoRow("BASS BOOST", if (info.bassBoostAvailable) "Didukung" else "Tidak tersedia")
        InfoRow("VIRTUALIZER", if (info.virtualizerAvailable) "Didukung" else "Tidak tersedia")
        val engineError = state.engineError
        if (engineError != null) {
            Text(
                text = engineError,
                color = ConsolePalette.Red,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, highlight: Boolean? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = ConsolePalette.TextDim,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
        Text(
            text = value,
            color = when (highlight) {
                true -> ConsolePalette.Green
                false -> ConsolePalette.Gold
                null -> ConsolePalette.TextPrimary
            },
            fontSize = 8.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
