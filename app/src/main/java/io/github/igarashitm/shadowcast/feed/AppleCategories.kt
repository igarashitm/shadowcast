package io.github.igarashitm.shadowcast.feed

/**
 * Apple Podcasts' category taxonomy: 19 top-level categories ([ShowFilters.TOP_LEVEL_CATEGORIES])
 * and their subcategories, as feeds name them in `<itunes:category>`. The Podcasts tab groups
 * and filters subscriptions by one top-level category each ([primary]).
 */
object AppleCategories {
    /** Where a show whose first category isn't one of Apple's goes. */
    const val OTHER = "Other"

    /**
     * A show's primary category: its first category, or that subcategory's top-level parent
     * ("Tech News" → "Technology"); [OTHER] when it isn't Apple's, null when there is none.
     */
    fun primary(categories: List<String>): String? {
        val first = categories.firstOrNull { it.isNotBlank() }?.trim() ?: return null
        return when (first) {
            in ShowFilters.TOP_LEVEL_CATEGORIES -> first
            else -> PARENTS[first] ?: OTHER
        }
    }

    /** Each subcategory's top-level parent. */
    val PARENTS: Map<String, String> = mapOf(
        "Books" to "Arts",
        "Design" to "Arts",
        "Fashion & Beauty" to "Arts",
        "Food" to "Arts",
        "Performing Arts" to "Arts",
        "Visual Arts" to "Arts",
        "Careers" to "Business",
        "Entrepreneurship" to "Business",
        "Investing" to "Business",
        "Management" to "Business",
        "Marketing" to "Business",
        "Non-profit" to "Business",
        "Comedy Interviews" to "Comedy",
        "Improv" to "Comedy",
        "Standup" to "Comedy",
        "Courses" to "Education",
        "How to" to "Education",
        "Language Learning" to "Education",
        "Self Improvement" to "Education",
        "Comedy Fiction" to "Fiction",
        "Drama" to "Fiction",
        "Science Fiction" to "Fiction",
        "Alternative Health" to "Health & Fitness",
        "Fitness" to "Health & Fitness",
        "Medicine" to "Health & Fitness",
        "Mental Health" to "Health & Fitness",
        "Nutrition" to "Health & Fitness",
        "Sexuality" to "Health & Fitness",
        "Education for Kids" to "Kids & Family",
        "Parenting" to "Kids & Family",
        "Pets & Animals" to "Kids & Family",
        "Stories for Kids" to "Kids & Family",
        "Animation & Manga" to "Leisure",
        "Automotive" to "Leisure",
        "Aviation" to "Leisure",
        "Crafts" to "Leisure",
        "Games" to "Leisure",
        "Hobbies" to "Leisure",
        "Home & Garden" to "Leisure",
        "Video Games" to "Leisure",
        "Music Commentary" to "Music",
        "Music History" to "Music",
        "Music Interviews" to "Music",
        "Business News" to "News",
        "Daily News" to "News",
        "Entertainment News" to "News",
        "News Commentary" to "News",
        "Politics" to "News",
        "Sports News" to "News",
        "Tech News" to "News",
        "Buddhism" to "Religion & Spirituality",
        "Christianity" to "Religion & Spirituality",
        "Hinduism" to "Religion & Spirituality",
        "Islam" to "Religion & Spirituality",
        "Judaism" to "Religion & Spirituality",
        "Religion" to "Religion & Spirituality",
        "Spirituality" to "Religion & Spirituality",
        "Astronomy" to "Science",
        "Chemistry" to "Science",
        "Earth Sciences" to "Science",
        "Life Sciences" to "Science",
        "Mathematics" to "Science",
        "Natural Sciences" to "Science",
        "Nature" to "Science",
        "Physics" to "Science",
        "Social Sciences" to "Science",
        "Documentary" to "Society & Culture",
        "Personal Journals" to "Society & Culture",
        "Philosophy" to "Society & Culture",
        "Places & Travel" to "Society & Culture",
        "Relationships" to "Society & Culture",
        "Baseball" to "Sports",
        "Basketball" to "Sports",
        "Cricket" to "Sports",
        "Fantasy Sports" to "Sports",
        "Football" to "Sports",
        "Golf" to "Sports",
        "Hockey" to "Sports",
        "Rugby" to "Sports",
        "Running" to "Sports",
        "Soccer" to "Sports",
        "Swimming" to "Sports",
        "Tennis" to "Sports",
        "Volleyball" to "Sports",
        "Wilderness" to "Sports",
        "Wrestling" to "Sports",
        "After Shows" to "TV & Film",
        "Film History" to "TV & Film",
        "Film Interviews" to "TV & Film",
        "Film Reviews" to "TV & Film",
        "TV Reviews" to "TV & Film",
    )
}
