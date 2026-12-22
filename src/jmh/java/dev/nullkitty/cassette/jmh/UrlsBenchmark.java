package dev.nullkitty.cassette.jmh;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.bundle.UrlReference;
import dev.nullkitty.cassette.bundle.Urls;
import dev.nullkitty.cassette.parser.CssParser;

/**
 * {@code Urls.rewrite} over a tree parsed once in setup.
 *
 * <ul>
 *   <li>{@link #declining} is the walk alone. It rebuilds no node, so what it allocates is one
 *       {@code UrlReference} and one {@code SourceSpan} per URL.</li>
 *   <li>{@link #appending} changes every URL, so it also rebuilds each node above one.</li>
 * </ul>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
public class UrlsBenchmark {

    @Param({ "SMALL", "MEDIUM", "LARGE" })
    public Corpus corpus;

    private Stylesheet ast;

    @Setup
    public void parseCorpus() {
        this.ast = CssParser.parse(this.corpus.bytes()).ast();
    }

    @Benchmark
    public void declining(Blackhole blackhole) {
        blackhole.consume(Urls.rewrite(this.ast, UrlReference::value));
    }

    @Benchmark
    public void appending(Blackhole blackhole) {
        blackhole.consume(Urls.rewrite(this.ast, reference -> reference.value() + "?v=1"));
    }
}
