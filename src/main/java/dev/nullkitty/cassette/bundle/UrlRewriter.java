package dev.nullkitty.cassette.bundle;

/**
 * Decides what one URL in a stylesheet becomes.
 *
 * <pre>{@code
 * UrlRewriter hashing = reference -> isRelative(reference.value())
 *         ? reference.value() + "?v=" + hashOf(reference.value())
 *         : reference.value();
 * }</pre>
 *
 * <p>The rewriter owns everything about what a URL means: whether it is relative, what it is
 * relative to, and whether one that cannot be resolved is an error. {@link Urls#rewrite} calls it
 * once per URL, in tree order.
 */
@FunctionalInterface
public interface UrlRewriter {

    /**
     * Rewrites one URL.
     *
     * <p>An exception thrown here ends the rewrite and reaches the caller of {@link Urls#rewrite}
     * unchanged.
     *
     * @param reference the URL and where it was written
     * @return the new URL, unescaped, or {@code reference.value()} to leave the URL as it is
     */
    String rewrite(UrlReference reference);
}
