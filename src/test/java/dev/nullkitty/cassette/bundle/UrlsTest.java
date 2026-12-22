package dev.nullkitty.cassette.bundle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.nullkitty.cassette.ast.ComponentValue;
import dev.nullkitty.cassette.ast.Declaration;
import dev.nullkitty.cassette.ast.FunctionValue;
import dev.nullkitty.cassette.ast.IdentToken;
import dev.nullkitty.cassette.ast.SourceSpan;
import dev.nullkitty.cassette.ast.StyleRule;
import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.ast.UrlToken;
import dev.nullkitty.cassette.parser.CssParser;
import dev.nullkitty.cassette.serializer.CssSerializer;
import dev.nullkitty.cassette.serializer.Formatting;
import dev.nullkitty.cassette.serializer.SerializerOptions;

/**
 * {@link Urls#rewrite}: which URLs it offers, what it tells the rewriter, and what it writes back.
 */
class UrlsTest {

    private static final UrlRewriter DECLINING = UrlReference::value;

    private static final UrlRewriter SUFFIXING = reference -> reference.value() + "?v";

    @Nested
    class Offered {

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
            a{b:url(a.png)}                               | a{b:url(a.png?v)}
            a{b:url("a.png")}                             | a{b:url("a.png?v")}
            a{b:url('a.png')}                             | a{b:url("a.png?v")}
            a{b:URL("a.png")}                             | a{b:URL("a.png?v")}
            a{--hero:url(a.png)}                          | a{--hero:url(a.png?v)}
            a{--hero:url("a.png")}                        | a{--hero:url("a.png?v")}
            a{b:image-set(url(a.png) 1x,url("b.png") 2x)} | a{b:image-set(url(a.png?v) 1x,url("b.png?v") 2x)}
            a{b:[url(a.png)]}                             | a{b:[url(a.png?v)]}
            a{b:url("a.png" crossorigin(anonymous))}      | a{b:url("a.png?v" crossorigin(anonymous))}
            @font-face{src:url(a.woff2) format("woff2")}  | @font-face{src:url(a.woff2?v) format("woff2")}
            @media (min-width:1px){a{b:url(a.png)}}       | @media(min-width:1px){a{b:url(a.png?v)}}
            a{&:hover{b:url(a.png)}}                      | a{&:hover{b:url(a.png?v)}}
            @document url(a.html){a{b:c}}                 | @document url(a.html?v){a{b:c}}
            """)
        void rewritesTheUrl(String css, String expected) {
            assertThat(minified(Urls.rewrite(parse(css), SUFFIXING))).isEqualTo(expected);
        }
    }

    @Nested
    class NotOffered {

        @ParameterizedTest
        @ValueSource(strings = { "@import url(a.css);",
                                 "@import url(\"a.css\") screen;",
                                 "@import \"a.css\";",
                                 "@namespace url(http://www.w3.org/1999/xhtml);",
                                 "a{b:image-set(\"a.png\" 1x)}",
                                 "a{b:src(\"a.png\")}",
                                 "a{b:url(a b.png)}",
                                 "a{b:\"url(a.png)\"}",
                                 "a[href=\"url(a.png)\"]{b:c}" })
        void offersNothing(String css) {
            assertThat(offered(parse(css))).isEmpty();
        }

        @Test
        void skipsAUrlFunctionWhoseFirstArgumentIsNoString() {
            // Only a hand-built tree holds one. The tokenizer reads 'url(a)' as a url-token.
            FunctionValue function =
                new FunctionValue("url", List.of(new IdentToken("a", SourceSpan.NONE)), SourceSpan.NONE);
            Stylesheet tree = withValue(parse("a{b:c}"), function);

            assertThat(offered(tree)).isEmpty();
        }
    }

    @Nested
    class Reference {

        @Test
        void givesBothSpellingsTheSameValue() {
            List<UrlReference> references = offered(parse("a{b:url(a.png) url(\"a.png\")}"));

            assertThat(references).extracting(UrlReference::value).containsExactly("a.png", "a.png");
        }

        @Test
        void saysWhichSpellingWasWritten() {
            List<UrlReference> references = offered(parse("a{b:url(a.png) url(\"a.png\") url('a.png')}"));

            assertThat(references).extracting(UrlReference::quoted).containsExactly(false, true, true);
        }

        @Test
        void spansTheWholeUrlInBothSpellings() {
            String css = "a{b:url(a.png) url(\"a.png\")}";

            List<UrlReference> references = offered(parse(css));

            assertThat(references).extracting(reference -> reference.span().text(css).toString())
                                  .containsExactly("url(a.png)", "url(\"a.png\")");
        }

        @Test
        void resolvesEscapes() {
            assertThat(offered(parse("a{b:url(a\\20 b.png)}"))).extracting(UrlReference::value)
                                                               .containsExactly("a b.png");
        }

        @Test
        void stripsTheWhitespaceAroundAnUnquotedUrl() {
            assertThat(offered(parse("a{b:url(  a.png  )}"))).extracting(UrlReference::value)
                                                             .containsExactly("a.png");
        }

        @Test
        void keepsTheWhitespaceInsideTheQuotes() {
            assertThat(offered(parse("a{b:url( \" a.png \" )}"))).extracting(UrlReference::value)
                                                                 .containsExactly(" a.png ");
        }

        @Test
        void arrivesInTreeOrder() {
            String css = "@font-face{src:url(1)}a{b:url(2);--c:url(3);d{e:url(4)}}@media x{f{g:url(5)}}";

            assertThat(offered(parse(css))).extracting(UrlReference::value)
                                           .containsExactly("1", "2", "3", "4", "5");
        }

        @Test
        void resolvesToTheFileOfABundle() {
            // ARRANGE
            Map<String, String> files = Map.of("main.css",
                                               "@import \"fonts/fonts.css\";a{b:url(hero.jpg)}",
                                               "fonts/fonts.css",
                                               "@font-face{src:url(a.woff2)}");
            Importer importer = (specifier, from) -> Optional.ofNullable(files.get(specifier))
                                                             .map(css -> source(specifier, css));
            BundleResult bundle = Bundler.bundle(List.of(source("main.css", files.get("main.css"))),
                                                 BundleOptions.builder().importer(importer).build());

            // ACT
            List<UrlReference> references = offered(bundle.ast());

            // ASSERT
            assertThat(references).extracting(reference -> bundle.sourceIndex().resolve(reference.span()).sourceId()
                                                           + ": "
                                                           + reference.value())
                                  .containsExactly("fonts/fonts.css: a.woff2", "main.css: hero.jpg");
        }

        private static Source source(String id, String css) {
            return new Source(id, css.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Nested
    class Replacement {

        @Test
        void returnsTheSameTreeWhenNothingChanged() {
            Stylesheet tree = parse("a{b:url(a.png);--c:url(\"d.png\")}@font-face{src:url(e.woff2)}");

            assertThat(Urls.rewrite(tree, DECLINING)).isSameAs(tree);
        }

        @Test
        void sharesTheRulesThatHoldNoChangedUrl() {
            Stylesheet tree = parse("a{b:url(keep.png)}c{d:url(change.png)}");

            Stylesheet rewritten = Urls.rewrite(tree,
                                                reference -> reference.value().replace("change", "changed"));

            assertThat(rewritten.children().getFirst()).isSameAs(tree.children().getFirst());
        }

        @Test
        void keepsTheSpanOfAChangedUrl() {
            Stylesheet tree = parse("a{b:url(a.png)}");

            Stylesheet rewritten = Urls.rewrite(tree, SUFFIXING);

            assertThat(firstValue(rewritten).span()).isEqualTo(firstValue(tree).span());
        }

        @Test
        void keepsAnUnquotedUrlAUrlToken() {
            Stylesheet rewritten = Urls.rewrite(parse("a{b:url(a.png)}"), reference -> "a b.png");

            assertThat(firstValue(rewritten)).isEqualTo(new UrlToken("a b.png", true, new SourceSpan(4, 10)));
        }

        @Test
        void writesQuotesWhenTheNewValueNeedsThem() {
            Stylesheet rewritten = Urls.rewrite(parse("a{b:url(a.png)}"), reference -> "a (1).png");

            assertThat(minified(rewritten)).isEqualTo("a{b:url(\"a (1).png\")}");
        }

        @Test
        void keepsTheUnterminatedFlag() {
            Stylesheet rewritten = Urls.rewrite(parse("a{b:url(a.png"), SUFFIXING);

            assertThat(firstValue(rewritten)).isInstanceOfSatisfying(UrlToken.class,
                                                                     token -> assertThat(token.terminated()).isFalse());
        }

        @Test
        void rejectsANullAnswer() {
            Stylesheet tree = parse("a{b:url(a.png)}");

            assertThatThrownBy(() -> Urls.rewrite(tree, reference -> null)).isInstanceOf(NullPointerException.class)
                                                                           .hasMessageContaining("decline");
        }

        @Test
        void letsTheRewritersExceptionThrough() {
            Stylesheet tree = parse("a{b:url(missing.png)}");
            IllegalStateException failure = new IllegalStateException("no such file");

            assertThatThrownBy(() -> Urls.rewrite(tree, reference -> {
                throw failure;
            })).isSameAs(failure);
        }
    }

    private static Stylesheet parse(String css) {
        return CssParser.parse(css).ast();
    }

    private static String minified(Stylesheet tree) {
        return CssSerializer.serialize(tree, SerializerOptions.builder().formatting(Formatting.MINIFIED).build());
    }

    private static List<UrlReference> offered(Stylesheet tree) {
        List<UrlReference> references = new ArrayList<>();

        Urls.rewrite(tree, reference -> {
            references.add(reference);
            return reference.value();
        });

        return references;
    }

    /**
     * The first component value of the first declaration of the first rule.
     */
    private static ComponentValue firstValue(Stylesheet tree) {
        StyleRule rule = (StyleRule) tree.children().getFirst();
        Declaration declaration = (Declaration) rule.body().getFirst();

        return declaration.value().getFirst();
    }

    /**
     * Replaces the value of the first declaration of the first rule.
     */
    private static Stylesheet withValue(Stylesheet tree, FunctionValue value) {
        StyleRule rule = (StyleRule) tree.children().getFirst();
        Declaration declaration = (Declaration) rule.body().getFirst();
        Declaration replaced =
            new Declaration(declaration.property(), List.of(value), declaration.important(), declaration.span());

        return new Stylesheet(List.of(new StyleRule(rule.selectors(), List.of(replaced), rule.span())), tree.span());
    }
}
