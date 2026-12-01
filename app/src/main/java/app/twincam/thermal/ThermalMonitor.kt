package app.twincam.thermal

import android.content.Context
import android.os.PowerManager
import app.twincam.domain.model.ThermalLevel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Kebijakan thermal PRD §10. */
object ThermalPolicy {
    fun level(status: Int): ThermalLevel = when {
        status >= PowerManager.THERMAL_STATUS_CRITICAL -> ThermalLevel.CRITICAL
        status == PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
        status == PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
        else -> ThermalLevel.NORMAL
    }
}

class ThermalMonitor(context: Context) {
    private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    val levels: Flow<ThermalLevel> = callbackFlow {
        val l = PowerManager.OnThermalStatusChangedListener { trySend(ThermalPolicy.level(it)) }
        pm.addThermalStatusListener(l)
        trySend(ThermalPolicy.level(pm.currentThermalStatus))
        awaitClose { pm.removeThermalStatusListener(l) }
    }
}
