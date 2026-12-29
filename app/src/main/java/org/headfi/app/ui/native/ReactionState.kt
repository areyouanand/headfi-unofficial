package org.headfi.app.ui.native

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.xenforo.ForumPost
import org.headfi.app.net.xenforo.XenForoUrls

// Zero means no reaction. Some themes show "You" without identifying which one.
internal val ForumPost.initialReaction: Int
    get() = if (!hasReacted) 0 else viewerReactionId ?: -1

internal fun ForumPost.countWithReaction(current: Int): Int {
    val others = ((reactionCount ?: 0) - if (hasReacted) 1 else 0).coerceAtLeast(0)
    return others + if (current == 0) 0 else 1
}

internal data class ReactionRequest(val url: String, val submitted: Int, val next: Int)

/** A selected non-Like can remain in the original page after the viewer removes it. */
internal fun ForumPost.offersDoubleTapLike(canPost: Boolean, active: Boolean): Boolean {
    if (reactionChoices.isEmpty()) return canDoubleTapLike(canPost, active)
    return canPost && !active && reactionUrl != null && reactionChoices.any { it.id == 1 }
}

internal fun ForumPost.reactionRequest(current: Int, choice: Int?, likeOnly: Boolean): ReactionRequest? {
    val id = postId?.takeIf { it > 0 } ?: return null
    if (likeOnly && (!offersDoubleTapLike(true, current != 0) || choice != null)) return null
    if (choice != null && (reactionUrl == null || choice != 0 && reactionChoices.none { it.id == choice })) return null
    if (choice == 0 && current == 0) return null
    val next = when {
        likeOnly -> 1
        choice != null -> if (choice == current) 0 else choice
        current != 0 -> 0
        else -> reactionChoices.firstOrNull { it.id == 1 }?.id ?: reactionChoices.firstOrNull()?.id ?: 1
    }
    // The single-tap Like fallback is used by Head-Fi themes without an anchor.
    val source = reactionUrl ?: XenForoUrls.reactionUrl(id)
    if (!XenForoUrls.isSiteUrl(source)) return null
    val url = source.toHttpUrlOrNull() ?: return null
    if (url.encodedPath.trimEnd('/') != "/posts/$id/react" ||
        url.queryParameterNames.any { it != "reaction_id" }) return null
    val submitted = when {
        next > 0 -> next
        url.queryParameter("reaction_id") == "0" -> 0
        current > 0 -> current // XenForo toggles the current reaction off.
        else -> reactionId?.takeIf { it > 0 } ?: 1
    }
    val endpoint = if (url.queryParameter("reaction_id") == null) source else
        url.newBuilder().setQueryParameter("reaction_id", submitted.toString()).build().toString()
    return ReactionRequest(endpoint, submitted, next)
}
