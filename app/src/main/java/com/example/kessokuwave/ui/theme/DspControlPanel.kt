package com.example.kessokuwave.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.kessokuwave.audio.AudioEngineFactory
import com.example.kessokuwave.audio.DspPresetManager
import com.example.kessokuwave.audio.LimiterMode
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val DiabloBg = Color(0xFF0E0E10)
private val DiabloCard = Color(0xFF17171B)
private val DiabloBorder = Color(0xFF2A2A32)
private val DiabloCrimson = Color(0xFFD91E41)
private val DiabloAmber = Color(0xFFFFB74D)
private val DiabloTextMuted = Color(0xFF9A9AA6)

private val EqPresets = listOf(
    "Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "V-Shape" to floatArrayOf(4.5f, 3.5f, 1.5f, -1f, -2f, -1.5f, 0.5f, 2.5f, 4f, 4.5f),
    "Bass+" to floatArrayOf(6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Vocal" to floatArrayOf(-1f, -1f, 0f, 1f, 2.5f, 3.5f, 3f, 1.5f, 0f, -0.5f),
    "Air" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0.5f, 1.5f, 2.5f, 4f, 5f)
)

@Composable
fun DspControlPanel(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dsp = AudioEngineFactory.dspProcessor

    var isBypassed by remember { mutableStateOf(dsp.isBypassed) }
    var isEqEnabled by remember { mutableStateOf(dsp.isEqEnabled) }
    var preampDb by remember { mutableFloatStateOf(dsp.preampGainDb) }
    var limiterMode by remember { mutableStateOf(dsp.limiterMode) }

    var eqBands by remember { mutableStateOf(dsp.eqBands.toList()) }
    var selectedBandIndex by remember { mutableIntStateOf(0) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    // Telemetri real-time (update tiap 60ms)
    var peakDb by remember { mutableFloatStateOf(dsp.peakDb) }
    var grDb by remember { mutableFloatStateOf(dsp.gainReductionDb) }
    var isClipping by remember { mutableStateOf(dsp.isClipping) }
    var encodingName by remember { mutableStateOf(dsp.lastEncodingName) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
                val parsed = DspPresetManager.parsePresetContent(content)
                DspPresetManager.applyImported(context, dsp, parsed)
                preampDb = dsp.preampGainDb
                isEqEnabled = dsp.isEqEnabled
                eqBands = dsp.eqBands.toList()
                statusMsg = "Imported ${parsed.rawFilterCount} band dari preset!"
            }.onFailure {
                statusMsg = "Gagal baca preset: ${it.message}"
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = DspPresetManager.exportToJson(dsp)
                context.contentResolver.openOutputStream(uri)
                    ?.bufferedWriter()
                    ?.use { it.write(json) }
                statusMsg = "Export sukses ke file .json!"
            }.onFailure {
                statusMsg = "Gagal export: ${it.message}"
            }
        }
    }

    // Auto-save tiap kali parameter berubah
    LaunchedEffect(preampDb, limiterMode, isEqEnabled, eqBands) {
        DspPresetManager.saveState(context, dsp)
    }

    LaunchedEffect(Unit) {
        while (true) {
            peakDb = dsp.peakDb
            grDb = dsp.gainReductionDb
            isClipping = dsp.isClipping
            encodingName = dsp.lastEncodingName
            delay(60L)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(DiabloBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. HEADER: Master DSP Status
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "32-bit Float DSP Engine",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isBypassed) "Bypassed • $encodingName" else "Active • $encodingName",
                    color = DiabloTextMuted,
                    fontSize = 12.sp
                )
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (!isBypassed) DiabloCrimson else Color(0xFF26262E),
                border = if (isBypassed) BorderStroke(1.dp, DiabloBorder) else null,
                modifier = Modifier.clickable {
                    isBypassed = !isBypassed
                    dsp.isBypassed = isBypassed
                }
            ) {
                Text(
                    text = if (!isBypassed) "DSP ACTIVE" else "BYPASSED",
                    color = if (!isBypassed) Color.White else DiabloTextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // 2. TELEMETRY CARD: Output Peak + Gain Reduction + Clip Reset
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DiabloCard,
            border = BorderStroke(1.dp, if (isClipping) DiabloCrimson else DiabloBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column {
                        Text("OUTPUT PEAK", color = DiabloTextMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (peakDb <= -95f) "-∞ dBFS" else String.format(Locale.US, "%.1f dBFS", peakDb),
                            color = if (isClipping) DiabloCrimson else Color.White,
                            fontSize = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column {
                        Text("GAIN REDUCTION", color = DiabloTextMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = String.format(Locale.US, "%.1f dB", grDb),
                            color = if (grDb < -0.1f) DiabloAmber else DiabloTextMuted,
                            fontSize = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (isClipping) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = DiabloCrimson,
                        modifier = Modifier.clickable {
                            dsp.resetClippingIndicator()
                            isClipping = false
                        }
                    ) {
                        Text(
                            text = "CLIP! Reset",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 3. SECTION: PREAMP GAIN STAGING
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DiabloCard,
            border = BorderStroke(1.dp, DiabloBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PREAMP GAIN", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = String.format(Locale.US, "%+.1f dB", preampDb),
                        color = if (preampDb > 0f) DiabloCrimson else DiabloAmber,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }

                Slider(
                    value = preampDb,
                    onValueChange = {
                        preampDb = it
                        dsp.preampGainDb = it
                    },
                    valueRange = -12f..12f,
                    colors = SliderDefaults.colors(
                        thumbColor = DiabloCrimson,
                        activeTrackColor = DiabloCrimson,
                        inactiveTrackColor = Color(0xFF2D2D36)
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("-12 dB", color = DiabloTextMuted, fontSize = 11.sp)
                    Text(
                        text = "Reset 0.0 dB",
                        color = DiabloAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            preampDb = 0f
                            dsp.preampGainDb = 0f
                            dsp.resetClippingIndicator()
                        }
                    )
                    Text("+12 dB", color = DiabloTextMuted, fontSize = 11.sp)
                }
            }
        }

        // 4. SECTION: LIMITER MODE
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DiabloCard,
            border = BorderStroke(1.dp, DiabloBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("OUTPUT LIMITER", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DiabloBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LimiterMode.entries.forEach { mode ->
                        val selected = limiterMode == mode
                        val label = when (mode) {
                            LimiterMode.TRANSPARENT -> "TRANSPARENT"
                            LimiterMode.ANALOG_WARM -> "ANALOG"
                            LimiterMode.OFF -> "OFF"
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) DiabloCrimson else Color.Transparent)
                                .clickable {
                                    limiterMode = mode
                                    dsp.limiterMode = mode
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else DiabloTextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (limiterMode == LimiterMode.OFF) DiabloTextMuted else DiabloCrimson)
                    )
                    Text(
                        text = when (limiterMode) {
                            LimiterMode.TRANSPARENT -> "Netral & bening — envelope-follower peak limiter (-0.3 dBFS)."
                            LimiterMode.ANALOG_WARM -> "Hangat & padat — saturasi halus berbasis tanh."
                            LimiterMode.OFF -> "Tanpa limiter — hanya safety clamp darurat [-1.0, 1.0]."
                        },
                        color = DiabloTextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 5. SECTION: 10-BAND PARAMETRIC EQ
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DiabloCard,
            border = BorderStroke(1.dp, DiabloBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "10-BAND PARAMETRIC EQ",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (isEqEnabled) DiabloCrimson else Color(0xFF26262E),
                            modifier = Modifier.clickable {
                                isEqEnabled = !isEqEnabled
                                dsp.isEqEnabled = isEqEnabled
                            }
                        ) {
                            Text(
                                text = if (isEqEnabled) "ON" else "OFF",
                                color = if (isEqEnabled) Color.White else DiabloTextMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = "Reset Flat",
                        color = DiabloAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            dsp.resetEq()
                            eqBands = dsp.eqBands.toList()
                        }
                    )
                }

                // Preset Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EqPresets.forEach { (name, gains) ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = DiabloBg,
                            border = BorderStroke(1.dp, DiabloBorder),
                            modifier = Modifier.clickable {
                                dsp.setEqPreset(gains)
                                eqBands = dsp.eqBands.toList()
                            }
                        ) {
                            Text(
                                text = name,
                                color = Color.White,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // 10 Vertical Sliders
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    eqBands.forEach { band ->
                        val isSelected = band.index == selectedBandIndex
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isSelected) DiabloCrimson.copy(alpha = 0.16f) else Color.Transparent
                                )
                                .clickable { selectedBandIndex = band.index }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (band.gainDb >= 0f) "+${band.gainDb.roundToInt()}" else "${band.gainDb.roundToInt()}",
                                color = if (isSelected) DiabloCrimson else DiabloTextMuted,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            VerticalEqSlider(
                                value = band.gainDb,
                                onValueChange = { newGain ->
                                    selectedBandIndex = band.index
                                    dsp.updateEqBand(
                                        index = band.index,
                                        frequencyHz = band.frequencyHz,
                                        gainDb = newGain,
                                        qFactor = band.qFactor
                                    )
                                    eqBands = dsp.eqBands.toList()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatFreqShort(band.frequencyHz),
                                color = if (isSelected) Color.White else DiabloTextMuted,
                                fontSize = 9.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                // Fine-Tuning Band Terpilih (Freq & Q)
                val activeBand = eqBands.getOrElse(selectedBandIndex) { eqBands.first() }
                HorizontalDivider(color = DiabloBorder)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "BAND %d  •  %d Hz  •  %+.1f dB  •  Q %.2f",
                            activeBand.index + 1,
                            activeBand.frequencyHz.roundToInt(),
                            activeBand.gainDb,
                            activeBand.qFactor
                        ),
                        color = DiabloAmber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("FREQ", color = DiabloTextMuted, fontSize = 10.sp, modifier = Modifier.width(38.dp))
                        Slider(
                            value = activeBand.frequencyHz,
                            onValueChange = { newFreq ->
                                dsp.updateEqBand(
                                    index = activeBand.index,
                                    frequencyHz = newFreq,
                                    gainDb = activeBand.gainDb,
                                    qFactor = activeBand.qFactor
                                )
                                eqBands = dsp.eqBands.toList()
                            },
                            valueRange = 20f..20000f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = DiabloCrimson,
                                activeTrackColor = DiabloCrimson,
                                inactiveTrackColor = Color(0xFF2D2D36)
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Q", color = DiabloTextMuted, fontSize = 10.sp, modifier = Modifier.width(38.dp))
                        Slider(
                            value = activeBand.qFactor,
                            onValueChange = { newQ ->
                                dsp.updateEqBand(
                                    index = activeBand.index,
                                    frequencyHz = activeBand.frequencyHz,
                                    gainDb = activeBand.gainDb,
                                    qFactor = newQ
                                )
                                eqBands = dsp.eqBands.toList()
                            },
                            valueRange = 0.2f..10f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = DiabloCrimson,
                                activeTrackColor = DiabloCrimson,
                                inactiveTrackColor = Color(0xFF2D2D36)
                            )
                        )
                    }
                }
            }
        }

        // 6. SECTION: IMPORT / EXPORT (JSON + fallback .TXT)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DiabloCard,
            border = BorderStroke(1.dp, DiabloBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "PRESET FILE (POWERAMP JSON / AUTOEQ .TXT)",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DiabloCrimson,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text("IMPORT JSON", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF26262E),
                        border = BorderStroke(1.dp, DiabloBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { exportLauncher.launch("kessoku_eq.json") }
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text("EXPORT JSON", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                statusMsg?.let { msg ->
                    Text(
                        text = msg,
                        color = DiabloAmber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalEqSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = -12f..12f,
        colors = SliderDefaults.colors(
            thumbColor = DiabloCrimson,
            activeTrackColor = DiabloCrimson,
            inactiveTrackColor = Color(0xFF2D2D36)
        ),
        modifier = modifier
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxHeight
                    )
                )
                layout(placeable.height, placeable.width) {
                    placeable.place(-placeable.width, 0)
                }
            }
            .width(120.dp)
            .height(28.dp)
    )
}

private fun formatFreqShort(freqHz: Float): String {
    return if (freqHz >= 1000f) {
        val k = freqHz / 1000f
        if (k % 1f == 0f) "${k.toInt()}k" else String.format(Locale.US, "%.1fk", k)
    } else {
        freqHz.roundToInt().toString()
    }
}