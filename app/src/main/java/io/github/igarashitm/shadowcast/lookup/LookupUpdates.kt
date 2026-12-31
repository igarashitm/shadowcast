package io.github.igarashitm.shadowcast.lookup

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How each update of a running lookup changes the sheet's cards: only the card asked for
 * [LookupUpdate]'s request changes, so a card the user has gone on from (or back past) isn't
 * overwritten. A complete answer, and a translation shown for no entry, get their words broken
 * for selecting; that runs on [wordDispatcher], since the first Japanese answer loads the
 * tokenizer's dictionary, which froze the app on the main thread.
 */
class LookupUpdates(
    private val breaker: WordBreaker,
    private val wordDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** The change [update] of the lookup for [request] makes, to apply to the cards as they are then. */
    suspend fun change(request: LookupRequest, update: LookupUpdate): (LookupStack) -> LookupStack {
        val status = when (update) {
            is LookupUpdate.Limited -> return { it.withLimited(request, update.reason) }

            is LookupUpdate.Asking -> return { it.asking(request, update.source) }

            LookupUpdate.DownloadingModel -> LookupStatus.DownloadingModel

            is LookupUpdate.DownloadingTranslation -> LookupStatus.DownloadingTranslation(update.language)

            is LookupUpdate.Answer -> LookupStatus.Answer(
                if (update.done) {
                    withContext(wordDispatcher) {
                        update.sections.sectionsWithWords(breaker)
                    }
                } else {
                    update.sections
                },
                update.done,
            )

            is LookupUpdate.Unavailable -> LookupStatus.Unavailable(update.reason)

            is LookupUpdate.NoEntry -> LookupStatus.NoEntry(
                update.expression,
                update.multiWord,
                withContext(wordDispatcher) { update.translation.withWords(breaker) },
                update.translatedBy,
            )
        }
        return { it.withStatus(request, status) }
    }

    /** The change for a lookup that failed unexpectedly with [error]: its card says why. */
    fun failed(request: LookupRequest, error: Throwable): (LookupStack) -> LookupStack {
        val message = LookupMessage.Failed(error.message ?: error.javaClass.simpleName)
        return { it.withStatus(request, LookupStatus.Unavailable(message)) }
    }
}
