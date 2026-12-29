package org.headfi.app.net.xenforo

/**
 * Only combine data from the same discussion. Fetching individual discussions to
 * construct a feed could mark them read before someone taps them.
 */
internal fun ThreadSummary.withPreview(
    matching: ThreadSummary?,
    editorial: String?,
    readPage: ThreadPostsPage? = null
): ThreadSummary {
    val item = matching?.takeIf { threadId != null && threadId == it.threadId }
    val page = readPage?.takeIf { page ->
        threadId != null && page.pageUrl?.let(XenForoUrls::threadId) == threadId
    }
    val matchingAuthor = page?.posts?.firstOrNull { it.author.equals(author, true) }
    val starter = item?.takeIf { !author.isNullOrBlank() && it.author.equals(author, true) }
    val reply = item?.takeIf { !author.isNullOrBlank() && it.lastPoster.equals(author, true) }
    return copy(
        isUnread = isUnread || item?.isUnread == true,
        unreadUrl = unreadUrl ?: item?.unreadUrl,
        authorProfileUrl = authorProfileUrl ?: starter?.authorProfileUrl ?: reply?.lastPosterProfileUrl ?: matchingAuthor?.profileUrl,
        authorAvatarUrl = authorAvatarUrl ?: starter?.authorAvatarUrl ?: reply?.lastPosterAvatarUrl ?: matchingAuthor?.avatarUrl,
        previewImageUrl = previewImageUrl ?: item?.previewImageUrl ?: ThreadMedia.image(editorial)
            ?: page?.posts?.asSequence()?.flatMap { it.blocks.asSequence() }
                ?.filterIsInstance<PostBlock.Image>()?.firstNotNullOfOrNull { ThreadMedia.image(it.url) },
        lastPoster = lastPoster ?: item?.lastPoster,
        lastPosterAvatarUrl = lastPosterAvatarUrl ?: item?.lastPosterAvatarUrl,
        lastPosterProfileUrl = lastPosterProfileUrl ?: item?.lastPosterProfileUrl,
        replyCount = replyCount ?: item?.replyCount
    )
}
