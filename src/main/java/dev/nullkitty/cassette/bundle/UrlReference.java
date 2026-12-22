package dev.nullkitty.cassette.bundle;

import java.util.Objects;

import dev.nullkitty.cassette.ast.SourceSpan;

/**
 * One {@code url()} in a stylesheet, as {@link Urls#rewrite} offers it to a {@link UrlRewriter}.
 *
 * <p>Both spellings arrive in this one form. {@code url(a.png)} and {@code url("a.png")} have the
 * same {@code value} and differ only in {@code quoted}.
 *
 * <p>The span says which file the URL was written in. In a bundle,
 * {@code BundleResult.sourceIndex().resolve(span)} names that file. In a tree from a single parse
 * every span belongs to the one source.
 *
 * @param value  the URL with escapes resolved. An unquoted URL has its surrounding whitespace
 *               stripped. A quoted one holds everything between the quotes.
 * @param span   the region of source the whole {@code url(...)} was parsed from
 * @param quoted whether the URL was written as a string inside {@code url(...)}
 */
public record UrlReference(String value, //
                           SourceSpan span,
                           boolean quoted) {

    /**
     * @throws NullPointerException if {@code value} or {@code span} is null
     */
    public UrlReference {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(span, "span");
    }
}
