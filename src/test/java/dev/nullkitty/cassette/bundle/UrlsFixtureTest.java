package dev.nullkitty.cassette.bundle;

import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.List;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.fixtures.Fixture;
import dev.nullkitty.cassette.fixtures.FixtureLoader;
import dev.nullkitty.cassette.fixtures.Golden;
import dev.nullkitty.cassette.parser.CssParser;
import dev.nullkitty.cassette.serializer.CssSerializer;

/**
 * Golden output of {@link Urls#rewrite} for every fixture that declares {@code urls.txt}.
 *
 * <p>The rewriter appends a suffix to every URL it is offered, so the golden shows which URLs were
 * offered and which were not. A single-input fixture appends {@code ?v=1}. A bundle fixture appends
 * {@code ?from=} and the id of the source the URL was written in, so the golden also shows that
 * each span resolves to its file.
 */
class UrlsFixtureTest {

    private static final String VARIANT = "urls.txt";

    @TestFactory
    List<DynamicTest> matchesGoldenRewrites() {
        return FixtureLoader.loadAll() //
                            .stream() //
                            .filter(fixture -> fixture.hasVariant(VARIANT)) //
                            .map(fixture -> dynamicTest(fixture.name(), () -> assertRewrite(fixture))) //
                            .toList();
    }

    private static void assertRewrite(Fixture fixture) {
        Stylesheet rewritten = fixture.isBundle() ? rewriteBundle(fixture) : rewriteInput(fixture);

        Golden.assertMatches(fixture, VARIANT, CssSerializer.serialize(rewritten));
    }

    private static Stylesheet rewriteInput(Fixture fixture) {
        return Urls.rewrite(CssParser.parse(fixture.input()).ast(), reference -> reference.value() + "?v=1");
    }

    private static Stylesheet rewriteBundle(Fixture fixture) {
        BundleResult bundle = BundleFixtures.bundle(fixture, BundleOptions.DEFAULTS);
        SourceIndex index = bundle.sourceIndex();

        return Urls.rewrite(bundle.ast(),
                            reference -> reference.value() + "?from=" + index.resolve(reference.span()).sourceId());
    }
}
