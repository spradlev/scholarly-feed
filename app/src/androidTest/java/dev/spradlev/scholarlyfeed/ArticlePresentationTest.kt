// SPDX-License-Identifier: AGPL-3.0-or-later

package dev.spradlev.scholarlyfeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArticlePresentationTest {
    @Test
    fun publishedDateDoesNotIncludeTime() {
        val publishedDate = formatArticleDate(1793188800000L)

        assertNotNull(publishedDate)
        assertFalse(requireNotNull(publishedDate).contains(":"))
    }

    @Test
    fun articleTextRemovesMarkupAndCollapsesWhitespace() {
        assertEquals(
            "Research findings support clear summaries.",
            cleanArticleText("<p>Research <strong>findings</strong> support<br/> clear summaries.</p>"),
        )
    }

    @Test
    fun articleTextDropsLinkedCrossReferencesAndNonArticleMarkup() {
        assertEquals(
            "The main finding.",
            cleanArticleText(
                "<p>The main <a href='/related'>related article</a> finding.</p>" +
                    "<script>tracking code</script>",
            ),
        )
    }

    @Test
    fun articleMixingKeepsRecencyBandsAndAvoidsAdjacentSourcesWhenPossible() {
        val recentArticles = listOf("a1", "a2", "a3", "b1", "b2", "b3").map { id ->
            FeedArticle(
                id = id,
                title = id,
                link = null,
                publishedAt = null,
                publishedAtMillis = 1_800_000_000_000L,
                excerpt = null,
                sourceUrl = if (id.startsWith("a")) "source-a" else "source-b",
                sourceTitle = id.first().toString(),
            )
        }
        val older = recentArticles.first().copy(
            id = "older",
            title = "older",
            publishedAtMillis = 1_800_000_000_000L - 7 * 60 * 60 * 1000L,
        )
        val undated = recentArticles.first().copy(
            id = "undated",
            title = "undated",
            publishedAtMillis = null,
        )

        val mixed = mixArticlesByRecency(recentArticles + older + undated, Random(5))

        assertEquals(recentArticles.map { it.id }.toSet(), mixed.take(6).map { it.id }.toSet())
        assertEquals("older", mixed[6].id)
        assertEquals("undated", mixed[7].id)
        assertTrue(
            mixed.take(6).zipWithNext().all { (first, second) ->
                first.sourceUrl != second.sourceUrl
            },
        )
    }
}
