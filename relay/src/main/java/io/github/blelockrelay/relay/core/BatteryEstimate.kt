package io.github.blelockrelay.relay.core

/**
 * Battery level from the first two bytes of the SESAME 5-family `mechStatus`.
 *
 * Since SDK 3.x the percentage comes from CANDY HOUSE's server (`CHBleHost.postBatteryData`), which this app
 * does not use. This is the local formula the SDK used before that (commit 230049f, 2025-10):
 * voltage = little-endian Int16 × 2 / 1000, mapped through a measured table.
 *
 * Unverified for SESAME 6 Pro: show it as an estimate, next to the voltage.
 */
object BatteryEstimate {
    private val VOLTS = doubleArrayOf(5.85, 5.82, 5.79, 5.76, 5.73, 5.70, 5.65, 5.60, 5.55, 5.50, 5.40, 5.20, 5.10, 5.0, 4.8, 4.6)
    private val PERCENT = doubleArrayOf(100.0, 95.0, 90.0, 85.0, 80.0, 70.0, 60.0, 50.0, 40.0, 32.0, 21.0, 13.0, 10.0, 7.0, 3.0, 0.0)

    /** Volts, or null if [mechStatus] is too short. */
    fun voltage(mechStatus: ByteArray): Double? {
        if (mechStatus.size < 2) return null
        val raw = ((mechStatus[1].toInt() and 0xFF) shl 8 or (mechStatus[0].toInt() and 0xFF)).toShort()
        return raw * 2.0 / 1000.0
    }

    fun percent(voltage: Double): Int {
        if (voltage >= VOLTS.first()) return PERCENT.first().toInt()
        if (voltage <= VOLTS.last()) return PERCENT.last().toInt()
        for (i in 0 until VOLTS.size - 1) {
            val upper = VOLTS[i]
            val lower = VOLTS[i + 1]
            if (voltage <= upper && voltage > lower) {
                val ratio = (voltage - lower) / (upper - lower)
                return ((PERCENT[i] - PERCENT[i + 1]) * ratio + PERCENT[i + 1]).toInt()
            }
        }
        return 0
    }
}
