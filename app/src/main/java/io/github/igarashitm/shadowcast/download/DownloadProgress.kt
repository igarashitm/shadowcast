package io.github.igarashitm.shadowcast.download

/** A download in progress, as shown in the notification; [total] is null when the server didn't say. */
data class ActiveDownload(val episodeId: String, val title: String, val downloaded: Long, val total: Long?) {
    /** 0-100, or null without a known size. */
    val percent: Int?
        get() = total?.takeIf { it > 0 }?.let { (downloaded * 100 / it).toInt().coerceIn(0, 100) }
}

/**
 * The downloads running in this process, in the order they started. Each [DownloadWorker] adds
 * itself, updates its progress and removes itself when it stops, so all of them can share one
 * notification. Workers run on several threads, hence the lock.
 */
class ActiveDownloads {
    private val active = LinkedHashMap<String, ActiveDownload>()

    fun update(download: ActiveDownload): List<ActiveDownload> = synchronized(active) {
        active[download.episodeId] = download
        active.values.toList()
    }

    fun remove(episodeId: String): List<ActiveDownload> = synchronized(active) {
        active.remove(episodeId)
        active.values.toList()
    }

    fun all(): List<ActiveDownload> = synchronized(active) { active.values.toList() }
}

/**
 * The progress of the shared download notification, kept apart from the notification glue for
 * tests. Its words come from string resources in [DownloadNotifications] (#64).
 */
object DownloadNotificationText {
    /** Overall percent when every size is known, otherwise null for an indeterminate bar. */
    fun percent(active: List<ActiveDownload>): Int? {
        if (active.isEmpty() || active.any { it.total == null || it.total <= 0 }) return null
        val total = active.sumOf { it.total ?: 0 }
        return (active.sumOf { it.downloaded } * 100 / total).toInt().coerceIn(0, 100)
    }
}

/** When to ask for the notification permission. */
object NotificationPermission {
    /** Android 13 introduced the permission. */
    const val SINCE_SDK = 33

    /**
     * Asks once, when the user starts a download, so the request comes with a reason. A denial is
     * final: downloads still run, only without a notification, and the app doesn't ask again.
     */
    fun shouldAsk(sdk: Int, granted: Boolean, askedBefore: Boolean): Boolean =
        sdk >= SINCE_SDK && !granted && !askedBefore
}
