/**
 * Several stylesheets as one: the coordinate space that makes it possible, and the map back out
 * of it.
 *
 * <p>The unit of work everywhere else in this library is one stylesheet. Here it is an ordered
 * list of them, concatenated in cascade order, and eventually with each {@code @import}
 * replaced by the sheet it names. What comes out is an ordinary {@code Stylesheet}, so
 * {@code Flattener}, {@code Optimizer} and {@code CssSerializer} take it unchanged.
 *
 * <p>The mechanism both halves share is one space of character offsets. Each source is given a
 * base and every span it produces is born shifted by it, so no tree is ever rebased and
 * assembling N sources costs N parses and nothing more. {@link
 * dev.nullkitty.cassette.bundle.SourceIndex} is the table that turns an offset in that space
 * back into a source and a position inside it.
 *
 * <p>{@code SourceSpan.text} does not work here. It slices whatever text it is handed, no single
 * text is right for every span in such a tree, and the wrong one returns the wrong characters
 * instead of failing, because the offsets are still in range. {@code SourceIndex.textOf} knows
 * which source a span belongs to.
 *
 * <p>This is not a module bundler. There is no tree-shaking, no code splitting and no dependency
 * graph output. Nor is it a resolver: cassette never touches a filesystem, a classpath or a
 * network. It hands a specifier to a caller-supplied importer and takes bytes back.
 *
 * <p>Inlining moves CSS into another file, and a relative {@code url()} then points somewhere
 * else. This library has no base-URL model, so the caller decides what each URL becomes:
 * {@link dev.nullkitty.cassette.bundle.Urls} offers every {@code url()} in a tree to a
 * caller-supplied function and writes the answers back.
 */
package dev.nullkitty.cassette.bundle;
