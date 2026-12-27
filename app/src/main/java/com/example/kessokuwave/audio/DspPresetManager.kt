package com.example.kessokuwave.audio

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class ImportedEqResult(
    val preampDb: Float? = null,
    val bands: List<EqBand> = emptyList(),
    val rawFilterCount: Int = 0
)

@OptIn(UnstableApi::class)
object DspPresetManager {

    private const val PREF_NAME = "kessoku_dsp_prefs"
    private const val KEY_PREAMP = "preamp_db"
    private const val KEY_LIMITER = "limiter_mode"
    private const val KEY_EQ_ENABLED = "eq_enabled"
    private const val KEY_BAND_PREFIX = "band_"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveState(context: Context, dsp: DspAudioProcessor) {
        val editor = prefs(context).edit()
        editor.putFloat(KEY_PREAMP, dsp.preampGainDb)
        editor.putString(KEY_LIMITER, dsp.limiterMode.name)
        editor.putBoolean(KEY_EQ_ENABLED, dsp.isEqEnabled)

        dsp.eqBands.forEach { band ->
            editor.putFloat("${KEY_BAND_PREFIX}${band.index}_freq", band.frequencyHz)
            editor.putFloat("${KEY_BAND_PREFIX}${band.index}_gain", band.gainDb)
            editor.putFloat("${KEY_BAND_PREFIX}${band.index}_q", band.qFactor)
        }
        editor.apply()
    }

    fun loadState(context: Context, dsp: DspAudioProcessor) {
        val p = prefs(context)
        if (!p.contains(KEY_PREAMP)) return

        dsp.preampGainDb = p.getFloat(KEY_PREAMP, 0f)
        dsp.isEqEnabled = p.getBoolean(KEY_EQ_ENABLED, true)

        val limiterName = p.getString(KEY_LIMITER, LimiterMode.TRANSPARENT.name)
        dsp.limiterMode = LimiterMode.entries.find { it.name == limiterName } ?: LimiterMode.TRANSPARENT

        for (i in 0 until 10) {
            val defaultFreq = DspAudioProcessor.DEFAULT_FREQUENCIES[i]
            val freq = p.getFloat("${KEY_BAND_PREFIX}${i}_freq", defaultFreq)
            val gain = p.getFloat("${KEY_BAND_PREFIX}${i}_gain", 0f)
            val q = p.getFloat("${KEY_BAND_PREFIX}${i}_q", 1.41f)
            dsp.updateEqBand(i, freq, gain, q)
        }
    }

    /** Export ke format JSON yang mudah dibaca ulang & kompatibel dengan preset JSON. */
    fun exportToJson(dsp: DspAudioProcessor, presetName: String = "Kessoku Wave Preset"): String {
        val root = JSONObject().apply {
            put("name", presetName)
            put("enabled", dsp.isEqEnabled)
            put("preamp", dsp.preampGainDb.toDouble())
            put("limiter", dsp.limiterMode.name)

            val bandsArray = JSONArray()
            dsp.eqBands.forEach { band ->
                bandsArray.put(
                    JSONObject().apply {
                        put("index", band.index)
                        put("type", 2)
                        put("frequency", band.frequencyHz.toDouble())
                        put("gain", band.gainDb.toDouble())
                        put("q", band.qFactor.toDouble())
                    }
                )
            }
            put("bands", bandsArray)
        }
        return JSONArray().put(root).toString(2)
    }

    /**
     * Parse file preset JSON (termasuk array ekspor Poweramp) dengan fallback ke format .txt.
     */
    fun parsePresetContent(content: String): ImportedEqResult {
        val trimmed = content.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return parseJsonPreset(trimmed)
        }
        return parsePowerampText(trimmed)
    }

    fun parseJsonPreset(jsonText: String): ImportedEqResult {
        val trimmed = jsonText.trimStart()
        val rootObj: JSONObject = when {
            trimmed.startsWith("[") -> {
                val arr = JSONArray(trimmed)
                arr.optJSONObject(0) ?: return ImportedEqResult()
            }
            trimmed.startsWith("{") -> JSONObject(trimmed)
            else -> return ImportedEqResult()
        }

        val targetObj: JSONObject? = findPresetObject(rootObj)

        val preampRaw = firstDoubleOrNull(
            targetObj ?: rootObj,
            "preamp", "preamp_db", "preampDb", "preampGain", "preamp_gain", "gain_db"
        ) ?: firstDoubleOrNull(rootObj, "preamp", "preamp_db", "preampDb")

        val bandsArray = firstArrayOrNull(
            targetObj ?: rootObj,
            "bands", "filters", "eq", "parametric", "items"
        ) ?: firstArrayOrNull(rootObj, "bands", "filters", "eq")

        val parsed = mutableListOf<EqBand>()
        if (bandsArray != null) {
            for (i in 0 until bandsArray.length()) {
                if (parsed.size >= 10) break
                val item = bandsArray.opt(i) ?: continue
                val band = when (item) {
                    is JSONObject -> parseBandObject(item, parsed.size)
                    is Number -> EqBand(
                        index = parsed.size,
                        frequencyHz = DspAudioProcessor.DEFAULT_FREQUENCIES[parsed.size],
                        gainDb = item.toFloat().coerceIn(-12f, 12f),
                        qFactor = 1.41f
                    )
                    else -> null
                }
                if (band != null) parsed.add(band)
            }
        }

        val finalBands = MutableList(10) { i ->
            parsed.getOrNull(i) ?: EqBand(
                index = i,
                frequencyHz = DspAudioProcessor.DEFAULT_FREQUENCIES[i],
                gainDb = 0f,
                qFactor = 1.41f
            )
        }

        return ImportedEqResult(
            preampDb = preampRaw?.toFloat()?.coerceIn(-12f, 12f),
            bands = finalBands,
            rawFilterCount = parsed.size
        )
    }

    private fun findPresetObject(obj: JSONObject?): JSONObject? {
        if (obj == null) return null
        val arrayKeys = listOf("presets", "eq_presets", "data", "items")
        for (key in arrayKeys) {
            val arr = obj.optJSONArray(key)
            if (arr != null && arr.length() > 0) {
                val first = arr.optJSONObject(0)
                if (first != null) return first
            }
        }
        return obj
    }

    private fun parseBandObject(obj: JSONObject, fallbackIndex: Int): EqBand? {
        val enabled = when {
            obj.has("enabled") -> obj.optBoolean("enabled", true)
            obj.has("on") -> obj.optBoolean("on", true)
            else -> true
        }

        val freq = firstDoubleOrNull(
            obj,
            "frequency", "freq", "frequencyHz", "fc", "center_freq", "centerFreq", "hz"
        )?.toFloat() ?: DspAudioProcessor.DEFAULT_FREQUENCIES[fallbackIndex]

        val gainRaw = firstDoubleOrNull(
            obj,
            "gain", "gainDb", "gain_db", "value", "level", "db"
        )?.toFloat() ?: return null

        val q = firstDoubleOrNull(
            obj,
            "q", "qFactor", "q_factor", "bandwidth", "bw"
        )?.toFloat() ?: 1.41f

        val effectiveGain = if (enabled) gainRaw else 0f
        return EqBand(
            index = fallbackIndex,
            frequencyHz = freq.coerceIn(20f, 20000f),
            gainDb = effectiveGain.coerceIn(-12f, 12f),
            qFactor = q.coerceIn(0.1f, 10f)
        )
    }

    private fun firstDoubleOrNull(obj: JSONObject?, vararg keys: String): Double? {
        if (obj == null) return null
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.opt(k)
            when (v) {
                is Number -> return v.toDouble()
                is String -> v.replace(',', '.').toDoubleOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun firstArrayOrNull(obj: JSONObject?, vararg keys: String): JSONArray? {
        if (obj == null) return null
        for (k in keys) {
            val arr = obj.optJSONArray(k)
            if (arr != null) return arr
        }
        return null
    }

    /** Fallback parser untuk format AutoEQ / Poweramp .txt */
    fun parsePowerampText(text: String): ImportedEqResult {
        var preampDb: Float? = null
        val parsedBands = mutableListOf<EqBand>()

        val preampRegex = Regex(
            """Preamp:\s*([+-]?\d+(?:[.,]\d+)?)\s*dB""",
            RegexOption.IGNORE_CASE
        )
        val filterRegex = Regex(
            """Filter\s+\d+:\s*(ON|OFF)?\s*(?:PK|LSC|HSC|LS|HS|LP|HP)?\s*Fc\s+([\d.,]+)\s*Hz\s+Gain\s+([+-]?[\d.,]+)\s*dB(?:\s+Q\s+([\d.,]+))?""",
            RegexOption.IGNORE_CASE
        )

        text.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            preampRegex.find(line)?.let { match ->
                match.groupValues[1].replace(',', '.').toFloatOrNull()?.let {
                    preampDb = it.coerceIn(-12f, 12f)
                }
                return@forEach
            }

            filterRegex.find(line)?.let { match ->
                val state = match.groupValues[1].uppercase()
                val freq = match.groupValues[2].replace(',', '.').toFloatOrNull() ?: return@forEach
                val gain = if (state == "OFF") 0f
                else match.groupValues[3].replace(',', '.').toFloatOrNull() ?: return@forEach
                val q = match.groupValues.getOrNull(4)
                    ?.replace(',', '.')
                    ?.toFloatOrNull()
                    ?.coerceIn(0.1f, 10f) ?: 1.41f

                if (parsedBands.size < 10) {
                    parsedBands.add(
                        EqBand(
                            index = parsedBands.size,
                            frequencyHz = freq.coerceIn(20f, 20000f),
                            gainDb = gain.coerceIn(-12f, 12f),
                            qFactor = q
                        )
                    )
                }
            }
        }

        val finalBands = MutableList(10) { i ->
            parsedBands.getOrNull(i) ?: EqBand(
                index = i,
                frequencyHz = DspAudioProcessor.DEFAULT_FREQUENCIES[i],
                gainDb = 0f,
                qFactor = 1.41f
            )
        }

        return ImportedEqResult(
            preampDb = preampDb,
            bands = finalBands,
            rawFilterCount = parsedBands.size
        )
    }

    fun applyImported(context: Context, dsp: DspAudioProcessor, result: ImportedEqResult) {
        result.preampDb?.let { dsp.preampGainDb = it }
        dsp.isEqEnabled = true
        result.bands.forEach { b ->
            dsp.updateEqBand(b.index, b.frequencyHz, b.gainDb, b.qFactor)
        }
        saveState(context, dsp)
    }
}