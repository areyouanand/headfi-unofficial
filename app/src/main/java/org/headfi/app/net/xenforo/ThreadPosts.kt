package org.headfi.app.net.xenforo

/** A span of style over a [RichText]'s characters, with no UI dependency. */
data class TextSpan(
    val start: Int,
    val end: Int,
    val kind: Kind,
    val url: String? = null
) {
    enum class Kind { BOLD, ITALIC, UNDERLINE, STRIKETHROUGH, CODE, LINK }
}

data class RichText(val text: String, val spans: List<TextSpan> = emptyList())

/** Renderable pieces of a forum post body. */
sealed interface PostBlock {
    data class Paragraph(val content: RichText) : PostBlock
    data class Quote(val text: String, val author: String? = null, val sourceUrl: String? = null) : PostBlock
    data class Image(val url: String, val alt: String? = null) : PostBlock
    data class SiteContent(val label: String) : PostBlock
}

/** One post in a thread. */
data class ForumPost(
    val postId: Int?,
    val author: String,
    val avatarUrl: String?,
    val authorTitle: String?,
    val timestamp: String?,
    val postNumber: String?,
    val permalink: String?,
    val isFirstPost: Boolean,
    val blocks: List<PostBlock>,
    /** XenForo's "Like"/reaction endpoint for this post, taken from the page. */
    val reactionUrl: String? = null,
    val reactionId: Int? = null,
    val reactionLabel: String? = null,
    val hasReacted: Boolean = false,
    /** Number of reactions on the post, parsed from the reactions bar. */
    val reactionCount: Int? = null,
    /** Exact posting time in epoch seconds (`data-time`), for a real date/time. */
    val postedAtEpoch: Long? = null,
    /** Per-post reply link, normally `/threads/<slug>.<id>/reply?quote=<postId>`. */
    val quoteUrl: String? = null,
    val profileUrl: String? = null,
    val isUnread: Boolean = false,
    /** Only actions offered by the signed-in user's page are included. */
    val siteActions: Map<String, String> = emptyMap(),
    /** IDs come from the site's own picker and this post's reaction controls. */
    val reactionChoices: List<ReactionChoice> = emptyList(),
    val viewerReactionId: Int? = null
)

/**
 * Turns the reactions bar's summary text into a count.
 *
 * XenForo renders the viewers' names, not a number: "You", "You and Bob",
 * "You, Bob and Carol", or "You and 3 others". Counting names also gives a
 * sensible result for the collapsed form.
 */
internal object ReactionSummary {

    fun countFrom(text: String?): Int? {
        val value = text?.trim().orEmpty()
        if (value.isEmpty()) return null

        val collapsed = Regex("""(\d+)\s+(?:others?|person|people)\b""", RegexOption.IGNORE_CASE)
            .find(value)
        val named = value.take(collapsed?.range?.first ?: value.length)
            .split(",", " and ").count { it.isNotBlank() }
        return (named + (collapsed?.groupValues?.get(1)?.toIntOrNull() ?: 0)).coerceAtLeast(1)
    }
}

data class ThreadPostsPage(
    val title: String?,
    val posts: List<ForumPost>,
    val pageNav: PageNav,
    /** CSRF token required to POST a reaction back to XenForo. */
    val csrfToken: String? = null,
    /** True when the viewer already watches this thread. */
    val isWatching: Boolean = false,
    val watchUrl: String? = null,
    val unwatchUrl: String? = null,
    val pageUrl: String? = null,
    val targetPostId: Int? = null,
    val loggedIn: Boolean = false,
    val pollTitle: String? = null,
    /** GET that contains the current editor. Never cache its fields with the thread. */
    val replyUrl: String? = null,
    val replyLocked: Boolean = false,
    val poll: ThreadPoll? = null
) {
    fun linkTo(post: ForumPost): String? = post.postId?.let { id ->
        pageUrl?.let { "$it#post-$id" } ?: XenForoUrls.postUrl(id)
    } ?: post.permalink
}
