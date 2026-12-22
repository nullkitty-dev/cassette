package dev.nullkitty.cassette.fuzz;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.bundle.UrlReference;
import dev.nullkitty.cassette.bundle.Urls;
import dev.nullkitty.cassette.parser.CssParser;
import dev.nullkitty.cassette.serializer.CssSerializer;
import dev.nullkitty.cassette.serializer.Formatting;
import dev.nullkitty.cassette.serializer.IdentifierEncoding;
import dev.nullkitty.cassette.serializer.SerializerOptions;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Invariants {@code Urls.rewrite} holds for any input and for any value a rewriter returns.
 */
class UrlsPropertiesTest {

    /**
     * One URL in every place and spelling the walk offers: unquoted, quoted, in a custom
     * property, with a modifier, and in an at-rule block the parser keeps as tokens.
     */
    private static final String EVERY_FORM =
        "a{b:url(x) url(\"x\");--c:url(x)}@font-face{src:url(\"x\" format(y)),url(x)}";

    private static final int URLS_IN_EVERY_FORM = 5;

    @Property
    void decliningReturnsTheSameTree(@ForAll(supplier = CssLikeArbitraries.Text.class) String css) {
        Stylesheet tree = CssParser.parse(css).ast();

        assertThat(Urls.rewrite(tree, UrlReference::value)).isSameAs(tree);
    }

    /**
     * Covers the switch from unquoted to quoted, which depends on the value and on the encoding.
     */
    @Property
    void aRewrittenValueReadsBackAsItself(@ForAll("urlValues") String value, //
                                          @ForAll Formatting formatting,
                                          @ForAll IdentifierEncoding encoding) {
        // ARRANGE
        SerializerOptions options =
            SerializerOptions.builder().formatting(formatting).identifierEncoding(encoding).build();
        Stylesheet rewritten = Urls.rewrite(CssParser.parse(EVERY_FORM).ast(), reference -> value);

        // ACT
        String css = CssSerializer.serialize(rewritten, options);

        // ASSERT
        assertThat(offered(CssParser.parse(css).ast())).as("read back from %s", css)
                                                       .hasSize(URLS_IN_EVERY_FORM)
                                                       .containsOnly(value);
    }

    /**
     * Any text a URL can hold after parsing. The parser replaces U+0000 and lone surrogates, so
     * neither can be a value.
     */
    @Provide
    Arbitrary<String> urlValues() {
        Arbitrary<String> ascii = Arbitraries.strings().withCharRange('\u0001', '\u007F').ofMaxLength(24);
        Arbitrary<String> unicode = Arbitraries.strings().withCharRange('\u0001', '\uD7FF').ofMaxLength(24);
        Arbitrary<String> shaped = Arbitraries.of("img/a.png", "a b", "a(1)", "a\"b", "a'b", "a\\b", " a ", "", "ä.png");

        return Arbitraries.oneOf(ascii, unicode, shaped);
    }

    private static List<String> offered(Stylesheet tree) {
        List<String> values = new ArrayList<>();

        Urls.rewrite(tree, reference -> {
            values.add(reference.value());
            return reference.value();
        });

        return values;
    }
}
