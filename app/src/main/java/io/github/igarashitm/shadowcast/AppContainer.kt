package io.github.igarashitm.shadowcast

import android.app.Application
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.data.PodcastRepository
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.feed.FeedFetcher

/**
 * App-wide singletons shared by the view models: one database, one HTTP client. Plain manual
 * wiring; the app is small enough not to need a dependency injection framework.
 */
class AppContainer(app: Application) {
    val database: ShadowcastDatabase by lazy { ShadowcastDatabase.create(app) }
    val episodes: EpisodeStore by lazy { EpisodeStore(app, database) }
    val podcasts: PodcastRepository by lazy { PodcastRepository(database, FeedFetcher(), episodes) }
}

class ShadowcastApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

val Application.container: AppContainer get() = (this as ShadowcastApplication).container
