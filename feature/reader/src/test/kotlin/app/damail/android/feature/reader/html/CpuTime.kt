package app.damail.android.feature.reader.html

/**
 * CPU time the current thread spends in [block]. The tests against quadratic scanning use it instead of the clock: on a
 * machine that builds several things at once the clock says more about the other builds. (By reflection because
 * `java.lang.management` exists in the test JVM but not in the Android API the tests compile against.)
 */
internal fun cpuSeconds(block: () -> Unit): Double {
    val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
    val time = Class.forName("java.lang.management.ThreadMXBean").getMethod("getCurrentThreadCpuTime")
    val start = time.invoke(bean) as Long
    block()
    return (time.invoke(bean) as Long - start) / 1_000_000_000.0
}
