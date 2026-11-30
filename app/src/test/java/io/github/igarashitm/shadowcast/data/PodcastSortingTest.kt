package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.feed.AppleCategories
import java.text.Collator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastSortingTest {
    private var nextId = 1L
    private val collator = Collator.getInstance(Locale.US).apply { strength = Collator.SECONDARY }

    private fun podcast(title: String, categories: String? = null, subscribedAt: Long = 0, latest: Long? = null) =
        PodcastWithCount(
            PodcastEntity(
                id = nextId++,
                feedUrl = "https://example.com/$title",
                title = title,
                author = null,
                description = null,
                link = null,
                artworkUrl = null,
                etag = null,
                lastModified = null,
                subscribedAt = subscribedAt,
                lastRefreshedAt = null,
                categories = categories,
            ),
            episodeCount = 1,
            unplayedCount = 0,
            latestPublishedAt = latest,
        )

    private val apple = podcast("apple talk", "Technology, Tech News", subscribedAt = 3, latest = 30)
    private val banana = podcast("Banana Hour", "Language Learning", subscribedAt = 1, latest = null)
    private val cherry = podcast("Cherry", "Technology", subscribedAt = 2, latest = 50)
    private val durian = podcast("durian", null, subscribedAt = 4, latest = 50)
    private val weird = podcast("Elder", "Homebrew Stuff", subscribedAt = 5, latest = 10)
    private val all = listOf(durian, weird, cherry, banana, apple)

    private val names = mapOf("Technology" to "Technology", "Education" to "Education", "Other" to "Other")

    private fun sections(sort: PodcastSort) =
        PodcastSorting.sections(all, sort, collator, { it.primaryCategory }) { names[it] ?: it }

    private fun titles(sort: PodcastSort) = sections(sort).flatMap { s -> s.podcasts.map { it.podcast.title } }

    @Test
    fun titlesSortWithTheLocalesCollatorIgnoringCase() {
        assertEquals(listOf("apple talk", "Banana Hour", "Cherry", "durian", "Elder"), titles(PodcastSort()))
        assertEquals(
            listOf("Elder", "durian", "Cherry", "Banana Hour", "apple talk"),
            titles(PodcastSort(PodcastOrder.Title, ascending = false)),
        )
    }

    @Test
    fun theDefaultsAreAToZAndNewestFirst() {
        assertTrue(PodcastSort().ascending)
        assertEquals(false, PodcastSort(PodcastOrder.Subscribed).ascending)
        assertEquals(true, PodcastSort(PodcastOrder.Category).ascending)
        assertEquals(false, PodcastSort(PodcastOrder.Updated).ascending)
    }

    @Test
    fun subscribedOrdersBySubscriptionTime() {
        assertEquals(
            listOf("Elder", "durian", "apple talk", "Cherry", "Banana Hour"),
            titles(PodcastSort(PodcastOrder.Subscribed)),
        )
        assertEquals(
            listOf("Banana Hour", "Cherry", "apple talk", "durian", "Elder"),
            titles(PodcastSort(PodcastOrder.Subscribed, ascending = true)),
        )
    }

    @Test
    fun recentlyUpdatedKeepsShowsWithoutEpisodesLastBothWays() {
        assertEquals(
            "a tie goes by title",
            listOf("Cherry", "durian", "apple talk", "Elder", "Banana Hour"),
            titles(PodcastSort(PodcastOrder.Updated)),
        )
        assertEquals(
            listOf("Elder", "apple talk", "Cherry", "durian", "Banana Hour"),
            titles(PodcastSort(PodcastOrder.Updated, ascending = true)),
        )
    }

    @Test
    fun categoriesGroupByPrimaryWithNoCategoryLast() {
        val groups = sections(PodcastSort(PodcastOrder.Category))
        assertEquals(listOf("Education", "Other", "Technology", null), groups.map { it.category })
        assertEquals(listOf("apple talk", "Cherry"), groups[2].podcasts.map { it.podcast.title })
        assertTrue(groups.all { it.grouped })

        val reversed = sections(PodcastSort(PodcastOrder.Category, ascending = false))
        assertEquals(listOf("Technology", "Other", "Education", null), reversed.map { it.category })
        assertEquals(
            "titles stay A to Z",
            listOf("apple talk", "Cherry"),
            reversed[0].podcasts.map {
                it.podcast.title
            },
        )
    }

    @Test
    fun aSubcategoryCountsUnderItsParentAndUnknownOnesUnderOther() {
        assertEquals("News", AppleCategories.primary(listOf("Tech News")))
        assertEquals("Education", AppleCategories.primary(listOf("Language Learning", "Technology")))
        assertEquals("Technology", AppleCategories.primary(listOf(" Technology", "Tech News")))
        assertEquals(AppleCategories.OTHER, AppleCategories.primary(listOf("Homebrew Stuff")))
        assertEquals(null, AppleCategories.primary(emptyList()))
        assertEquals(null, AppleCategories.primary(listOf("")))
    }

    @Test
    fun chipsCountPrimaryCategoriesByCountThenName() {
        val chips = PodcastSorting.chips(all.map { it.primaryCategory }, collator) { names[it] ?: it }
        assertEquals(listOf("Technology" to 2, "Education" to 1, "Other" to 1), chips)
    }

    @Test
    fun fewerThanTwoCategoriesHaveNoChips() {
        assertEquals(
            emptyList<Pair<String, Int>>(),
            PodcastSorting.chips(listOf("Technology", "Technology", null), collator) {
                it
            },
        )
        assertEquals(emptyList<Pair<String, Int>>(), PodcastSorting.chips(listOf(null), collator) { it })
    }
}
