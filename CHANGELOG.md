# Changelog

## [2.0.0] - 2026-12-23

### Fixed

* **Deeply nested rules and selectors no longer overflow the stack.**
  The 512-level bound covered brackets only.
  About three thousand nested style rules, group rules or `:is()` lists threw `StackOverflowError`.
  One bound now covers all of them, and the parse reports `nesting too deep` once.
  A nested selector list counts as four levels, because it takes about four times the stack, so `:is()` nests at most 128 deep.
  The bound holds on a 512 KB thread stack.

* **Deep bracket nesting inside a selector no longer needs memory quadratic in the depth.**

* **Flattening no longer multiplies without limit.**
  Twenty-two nested levels of two selectors each turned 400 bytes into 419 MB.
  A rule that would flatten to more than 4,096 selectors is now dropped and reported as an error.

* **Bundling no longer inlines without limit.**
  A repeated `@import` is inlined every time, so an import graph could grow exponentially within the depth bound.
  Imports now inline at most 64 MiB per bundle; an `@import` past that stays in the output and is reported once.

### Added

* **`Flattener.flatten(Stylesheet, NestingExpansion, Consumer<Diagnostic>)`**, which reports each rule the selector budget dropped.

* **`Urls.rewrite(Stylesheet, UrlRewriter)`**, which offers every `url()` in a tree to a caller's function and writes the answers back.
  A bundler uses it to make relative URLs fit the combined file, or to append a content hash.
  Both spellings, `url(x)` and `url("x")`, arrive as one `UrlReference`, and its span names the file the URL was written in.
  URLs in custom properties and in `@font-face` are included; the specifier of an `@import` is not.

### Changed

* **`@starting-style` and `@scope` parse as `ConditionalGroupRule`, not `AtRule`.**
  This is the change that makes this release 2.0.0.
  A consumer switching on the node type sees a different type for the same input.
  Code matching `AtRule` named `starting-style` or `scope` has to match `ConditionalGroupRule` instead.
  The rules inside both are now flattened, and a nested `@starting-style` is hoisted around its parent's selector like `@media`.
  `@scope` reads declarations written directly in it, at any level.

* **Flattening keeps `@scope` and every opaque at-rule inside the style rule they were written in.**
  Both were hoisted out bare, which dropped the parent selector: `.btn { @apply px-4 }` became a top-level `@apply px-4;`.
  Flattened output can therefore hold an at-rule inside a style rule. It never holds a style rule inside one.

* **`Optimizations.all()` and a bare `-O` no longer include `dropZeroUnits` and `compactNumbers`.**
  `dropZeroUnits` turned `flex: 1 0px` into `flex: 1 0`, which sets a different property.
  `compactNumbers` turned `unicode-range: U+0025-00FF` into `U25-0FF`.
  Both stay available by name, as `-O=drop-zero-units,compact-numbers`.

## [1.0.0] - 2026-08-30

First public release.

### Added

* **Parsing** per CSS Syntax Level 3, with the spec's error recovery.
  Nothing throws on malformed input, `StackOverflowError` included, because recursion is bounded.
  Malformed input becomes a `Diagnostic` and the parse continues.

* **An AST** in which every node knows the byte range it came from, and parent spans contain their children's.

* **Selectors** per Selectors Level 4, including forgiving lists and specificity.

* **Nesting** per CSS Nesting Level 1, and a flattener that lowers it to CSS 2.x for targets that cannot handle it.

* **Serialization** with pretty and minified formatting.
  `minify` means whitespace and comments and nothing else.
  Output is a fixed point of its own round trip.

* **An optimizer** for transforms that change what a stylesheet says.
  Every one is opt-in, because none of them is free of semantics.

* **Bundling**: several sources in one coordinate space with `@import` resolution, and `BundleResult.sourceIndex()` to map any span back to the file that wrote it.

* **Source maps** per ECMA-426, generated alongside the CSS, whose bytes are identical to what a plain serialize returns.

* **Encoding detection** per WHATWG Encoding, from a BOM or an `@charset`, with a diagnostic when the label is unknown.

* **A CLI** with three verbs, `format`, `minify` and `check`, where `check` writes nothing and exits nonzero if anything is wrong.
  It ships as `cassette-1.0.0-cli.jar` on the GitHub release, not on Maven Central.

* **A GraalVM native image** of that CLI, for startup.

### Notes

* Zero runtime dependencies, and that is policy rather than a current fact.
* A JPMS module, `dev.nullkitty.cassette`.
* Java 21 or later.
* There is no cascade, no computed values and no CSSOM, and each is a stated non-goal.

[2.0.0]: https://github.com/nullkitty-dev/cassette/releases/tag/v2.0.0
[1.0.0]: https://github.com/nullkitty-dev/cassette/releases/tag/v1.0.0
