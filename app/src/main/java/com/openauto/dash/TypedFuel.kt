package com.openauto.dash

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/*
 * The fuel the driver says is in the tank, in litres, for when the level
 * can't be read: no OBD adapter linked, or a car whose engine computer
 * answers NO DATA to PID 012F (on many VW/Audi the level lives in the
 * cluster). Burnt down with the kilometres driven since, at the car's real
 * consumption, so the fuel-to-destination card has a range to compare the
 * route with. A level read from the car always wins over it.
 */

/** [liters] in the tank as of [at], with [drivenSince] kilometres driven after it. */
internal data class TypedFuel(val liters: Double, val at: Long, val drivenSince: Double = 0.0) {

    /** What's left now at [per100] litres per 100 km: never below zero. */
    fun litersNow(per100: Double): Double = (liters - drivenSince * per100.coerceAtLeast(0.0) / 100).coerceAtLeast(0.0)

    /** The range what's left gives at [per100] litres per 100 km. */
    fun rangeKm(per100: Double): Int = if (per100 <= 0.0) 0 else (litersNow(per100) / per100 * 100).roundToInt()

    fun drove(distanceKm: Double): TypedFuel =
        if (distanceKm <= 0.0) this else copy(drivenSince = drivenSince + distanceKm)

    companion object {
        const val MAX_LITERS = 200.0

        /** Plausible consumption for a calibration off the dashboard's range. */
        val SANE_USE = 3.0..30.0

        /**
         * The consumption the car's own trip computer counts on: [liters] in the tank
         * and the [panelKm] of range it shows for them. Null when implausible.
         */
        fun useFromPanel(liters: Double, panelKm: Int): Double? =
            if (panelKm <= 0 || liters <= 0.0) null else (liters / panelKm * 100).takeIf { it in SANE_USE }

        /** Typed litres: "35", "35,5", "35.5 L"; null when it isn't a plausible amount. */
        fun parse(text: String): Double? {
            val clean = text.trim().replace(',', '.').filter { it.isDigit() || it == '.' }
            if (clean.isEmpty() || clean.count { it == '.' } > 1) return null
            return clean.toDoubleOrNull()?.takeIf { it > 0.0 && it <= MAX_LITERS }
        }
    }
}

internal object TypedFuelStore {
    private const val PREFS = "fuel_typed_liters"
    /** The range typed until v1.0.834: dropped, it was a different measure. */
    private const val OLD_PREFS = "fuel_typed_range"
    private var appContext: Context? = null
    private val _state = MutableStateFlow<TypedFuel?>(null)
    val state: StateFlow<TypedFuel?> = _state.asStateFlow()
    private var drivenUnsaved = 0.0
    private val _panelUse = MutableStateFlow<Double?>(null)
    /** The consumption worked out from the range the car's dashboard showed, when the driver gave it. */
    val panelUse: StateFlow<Double?> = _panelUse.asStateFlow()

    fun start(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        app.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val l = p.getFloat("liters", -1f).toDouble()
        if (l > 0) _state.value = TypedFuel(l, p.getLong("at", 0L), p.getFloat("driven", 0f).toDouble())
        p.getFloat("panel_use", -1f).toDouble().takeIf { it in TypedFuel.SANE_USE }?.let { _panelUse.value = it }
    }

    /** The driver says [liters] are in the tank now; null forgets it. */
    fun set(liters: Double?) {
        _state.value = liters?.takeIf { it > 0 }?.let { TypedFuel(it, System.currentTimeMillis()) }
        drivenUnsaved = 0.0
        save()
    }

    /** Just filled up: the car profile's tank. */
    fun fullTank(car: CarProfile = CarProfileStore.current) = set(car.tank)

    /**
     * The consumption the range is worked out at: the one matched to the car's own
     * dashboard range, else the fill-up log's average, else the car profile's.
     */
    fun per100(car: CarProfile = CarProfileStore.current): Double = _panelUse.value ?: FuelLog.litersPer100() ?: car.typicalUse

    /** The dashboard shows [panelKm] of range for the [liters] in the tank: match the consumption to it. */
    fun matchPanel(liters: Double, panelKm: Int): Boolean {
        val use = TypedFuel.useFromPanel(liters, panelKm) ?: return false
        _panelUse.value = use
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putFloat("panel_use", use.toFloat())?.apply()
        return true
    }

    /** The drive monitor (or the GPS trip) counted [km] more kilometres. */
    fun drove(km: Double) {
        val now = _state.value ?: return
        if (km <= 0.0) return
        _state.value = now.drove(km)
        drivenUnsaved += km
        if (drivenUnsaved >= 1.0) {
            drivenUnsaved = 0.0
            save()
        }
    }

    private fun save() {
        val app = appContext ?: return
        val s = _state.value
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (s == null) { remove("liters"); remove("at"); remove("driven") } else {
                putFloat("liters", s.liters.toFloat())
                putLong("at", s.at)
                putFloat("driven", s.drivenSince.toFloat())
            }
        }.apply()
    }
}
