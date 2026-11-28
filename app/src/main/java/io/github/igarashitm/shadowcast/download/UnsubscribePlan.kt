package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import java.io.File
import java.net.URI

/**
 * What removing a podcast leaves to clean up after its rows are deleted: the download jobs to
 * cancel and the files to delete. Only episodes with a download, a partial file or a job are
 * touched, so a podcast with hundreds of episodes is removed in moments, not one episode at a
 * time.
 */
data class UnsubscribePlan(val cancel: List<String>, val files: List<File>) {
    companion object {
        /** [partFile] gives an episode's partial download, from where its download goes. */
        fun of(episodes: List<EpisodeEntity>, partFile: (EpisodeEntity) -> File?): UnsubscribePlan {
            val cancel = episodes.filter { it.download != null }.map { it.id }
            val files = episodes.flatMap { e ->
                listOfNotNull(
                    e.localUri?.let {
                        runCatching { URI(it) }.getOrNull()
                    }?.takeIf { it.scheme == "file" }?.let(::File),
                    partFile(e).takeIf { e.download != null || e.downloadedBytes > 0 },
                )
            }
            return UnsubscribePlan(cancel, files)
        }
    }
}
