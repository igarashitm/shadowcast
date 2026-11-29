package io.github.igarashitm.shadowcast.benchmark

import android.os.Build
import java.io.File

/** What benchmarks report about the device and the app's memory. */
object ProcessStats {
    /** The app's resident memory now (VmRSS), or null where /proc can't be read. */
    fun residentBytes(): Long? = runCatching {
        File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmRSS:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLong()?.times(1024)
    }.getOrNull()

    fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.SOC_MODEL}), Android " +
        "${Build.VERSION.RELEASE}, ${Runtime.getRuntime().availableProcessors()} cores, ${Build.SUPPORTED_ABIS.first()}"
}
