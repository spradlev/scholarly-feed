// SPDX-License-Identifier: AGPL-3.0-or-later

package dev.spradlev.scholarlyfeed

import java.text.DateFormat
import java.util.Date
import kotlin.random.Random
import org.jsoup.Jsoup

internal fun formatArticleDate(publishedAtMillis: Long?): String? =
    publishedAtMillis?.let { timestamp ->
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestamp))
    }

internal fun cleanArticleText(value: String): String =
    Jsoup.parseBodyFragment(value).apply {
        select("a, script, style, noscript, svg, iframe, [aria-hidden=true]").remove()
    }
        .text()
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([.,!?;:])"), "$1")
        .trim()

internal fun mixArticlesByRecency(
    articles: List<FeedArticle>,
    random: Random = Random.Default,
): List<FeedArticle> {
    val recencyWindowMillis = 6 * 60 * 60 * 1000L
    val datedGroups = articles
        .filter { it.publishedAtMillis != null }
        .groupBy { Math.floorDiv(requireNotNull(it.publishedAtMillis), recencyWindowMillis) }
    val undated = articles.filter { it.publishedAtMillis == null }

    return buildList {
        datedGroups.entries.sortedByDescending { it.key }.forEach { (_, group) ->
            addAll(mixArticlesAcrossSources(group, random))
        }
        addAll(mixArticlesAcrossSources(undated, random))
    }
}

private fun mixArticlesAcrossSources(
    articles: List<FeedArticle>,
    random: Random,
): List<FeedArticle> {
    val remaining = articles.shuffled(random).toMutableList()
    val mixed = mutableListOf<FeedArticle>()
    var previousSource: String? = null

    while (remaining.isNotEmpty()) {
        val nextIndex = remaining.indices.firstOrNull { index ->
            remaining[index].sourceUrl != previousSource
        } ?: 0
        val next = remaining.removeAt(nextIndex)
        mixed += next
        previousSource = next.sourceUrl
    }
    return mixed
}
