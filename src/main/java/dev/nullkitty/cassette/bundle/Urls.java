package dev.nullkitty.cassette.bundle;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

import dev.nullkitty.cassette.ast.AtRule;
import dev.nullkitty.cassette.ast.ComponentValue;
import dev.nullkitty.cassette.ast.ConditionalGroupRule;
import dev.nullkitty.cassette.ast.Declaration;
import dev.nullkitty.cassette.ast.FunctionValue;
import dev.nullkitty.cassette.ast.Node;
import dev.nullkitty.cassette.ast.SimpleBlock;
import dev.nullkitty.cassette.ast.StringToken;
import dev.nullkitty.cassette.ast.StyleRule;
import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.ast.UrlToken;
import dev.nullkitty.cassette.ast.WhitespaceToken;

/**
 * Rewrites every {@code url()} in a stylesheet through a caller's function.
 *
 * <pre>{@code
 * BundleResult bundle = Bundler.bundle(sources, options);
 *
 * Stylesheet rewritten = Urls.rewrite(bundle.ast(), reference -> {
 *     String file = bundle.sourceIndex().resolve(reference.span()).sourceId();
 *     return relativeToOutput(file, reference.value());
 * });
 * }</pre>
 *
 * <p>The rewriter decides what a URL means and what it becomes. This class finds the URLs and
 * writes the answers back into the tree. It works the same on a bundle and on a single parse.
 *
 * <h2>What is offered</h2>
 *
 * <p>A URL is offered in two forms: the unquoted {@code url(a.png)}, and a {@code url} function
 * whose first argument is a string, such as {@code url("a.png")}. Arguments after the string are
 * URL modifiers and stay as they are. The walk finds both forms in declaration values, custom
 * properties included, in function arguments and bracketed blocks at any depth, in at-rule
 * preludes, and in the block of an at-rule such as {@code @font-face}.
 *
 * <p>Not offered are:
 *
 * <ul>
 *   <li>the prelude of {@code @import} and {@code @namespace},</li>
 *   <li>a string outside {@code url()}, such as the one in {@code image-set("a.png" 1x)},</li>
 *   <li>a bad-url token, and a {@code url} function whose first argument is not a string.</li>
 * </ul>
 *
 * <p>An {@code @import} that a bundle left in the output keeps its specifier. When it came from an
 * inlined file, a relative specifier is then relative to the wrong file.
 *
 * <h2>What is written back</h2>
 *
 * <p>A changed URL replaces its node and keeps the node's type and span. The serializer chooses
 * the spelling as it does for any tree: a quoted URL stays quoted, and an unquoted one stays
 * unquoted unless the new value needs quotes.
 */
public final class Urls {

    private static final String URL = "url";

    private static final String IMPORT = "import";

    private static final String NAMESPACE = "namespace";

    private final UrlRewriter rewriter;

    private final UnaryOperator<Node> node = this::node;

    private final UnaryOperator<ComponentValue> value = this::value;

    private Urls(UrlRewriter rewriter) {
        this.rewriter = rewriter;
    }

    /**
     * Offers every URL in {@code stylesheet} to {@code rewriter}, in tree order.
     *
     * @param stylesheet the tree to rewrite
     * @param rewriter   what each URL becomes
     * @return the rewritten tree, or {@code stylesheet} itself when no URL changed
     * @throws NullPointerException if an argument is null, or if the rewriter returns null
     */
    public static Stylesheet rewrite(Stylesheet stylesheet, //
                                     UrlRewriter rewriter) {
        Objects.requireNonNull(stylesheet, "stylesheet");
        Objects.requireNonNull(rewriter, "rewriter");

        return new Urls(rewriter).stylesheet(stylesheet);
    }

    private Stylesheet stylesheet(Stylesheet stylesheet) {
        List<Node> children = each(stylesheet.children(), this.node);

        return children == stylesheet.children() ? stylesheet : new Stylesheet(children, stylesheet.packedSpan());
    }

    private Node node(Node node) {
        return switch (node) {
            case Stylesheet nested -> stylesheet(nested);
            case StyleRule rule -> styleRule(rule);
            case ConditionalGroupRule rule -> groupRule(rule);
            case AtRule rule -> atRule(rule);
            case Declaration declaration -> declaration(declaration);
            case ComponentValue component -> value(component);

            // No selector contains a URL.
            default -> node;
        };
    }

    private StyleRule styleRule(StyleRule rule) {
        List<Node> body = each(rule.body(), this.node);

        return body == rule.body() ? rule : new StyleRule(rule.selectors(), body, rule.packedSpan());
    }

    private ConditionalGroupRule groupRule(ConditionalGroupRule rule) {
        List<ComponentValue> prelude = each(rule.prelude(), this.value);
        List<Node> body = each(rule.body(), this.node);

        if (prelude == rule.prelude() && body == rule.body()) {
            return rule;
        }

        return new ConditionalGroupRule(rule.name(), prelude, body, rule.packedSpan());
    }

    private AtRule atRule(AtRule rule) {
        // The importer owns an @import's specifier, and an @namespace URL names no resource.
        boolean ownsItsUrl = rule.nameIs(IMPORT) || rule.nameIs(NAMESPACE);

        List<ComponentValue> prelude = ownsItsUrl ? rule.prelude() : each(rule.prelude(), this.value);
        List<ComponentValue> block = rule.isStatement() ? null : each(rule.block(), this.value);

        if (prelude == rule.prelude() && block == rule.block()) {
            return rule;
        }

        return new AtRule(rule.name(), prelude, block, rule.packedSpan());
    }

    private Declaration declaration(Declaration declaration) {
        List<ComponentValue> value = each(declaration.value(), this.value);

        if (value == declaration.value()) {
            return declaration;
        }

        return new Declaration(declaration.property(), value, declaration.important(), declaration.packedSpan());
    }

    private ComponentValue value(ComponentValue value) {
        return switch (value) {
            case UrlToken token -> urlToken(token);
            case FunctionValue function when function.nameIs(URL) -> urlFunction(function);
            case FunctionValue function -> function(function);
            case SimpleBlock block -> block(block);
            default -> value;
        };
    }

    private FunctionValue function(FunctionValue function) {
        List<ComponentValue> arguments = each(function.arguments(), this.value);

        if (arguments == function.arguments()) {
            return function;
        }

        return new FunctionValue(function.name(), arguments, function.packedSpan());
    }

    private SimpleBlock block(SimpleBlock block) {
        List<ComponentValue> contents = each(block.contents(), this.value);

        return contents == block.contents() ? block : new SimpleBlock(block.open(), contents, block.packedSpan());
    }

    private UrlToken urlToken(UrlToken token) {
        String rewritten = ask(token.value(), token, false);

        if (rewritten.equals(token.value())) {
            return token;
        }

        return new UrlToken(rewritten, token.terminated(), token.packedSpan());
    }

    /**
     * Rewrites the string of a {@code url("...")} function and keeps its other arguments.
     */
    private FunctionValue urlFunction(FunctionValue function) {
        List<ComponentValue> arguments = function.arguments();
        int first = firstArgument(arguments);

        if (first < 0 || arguments.get(first) instanceof StringToken == false) {
            return function;
        }

        StringToken string = (StringToken) arguments.get(first);
        String rewritten = ask(string.value(), function, true);

        if (rewritten.equals(string.value())) {
            return function;
        }

        List<ComponentValue> replaced = new ArrayList<>(arguments);
        replaced.set(first, new StringToken(rewritten, string.terminated(), string.packedSpan()));

        return new FunctionValue(function.name(), replaced, function.packedSpan());
    }

    /**
     * Finds the first argument that is not whitespace.
     *
     * @return its index, or -1 when there is none
     */
    private static int firstArgument(List<ComponentValue> arguments) {
        for (int index = 0; index < arguments.size(); index++) {
            if (arguments.get(index) instanceof WhitespaceToken == false) {
                return index;
            }
        }

        return -1;
    }

    private String ask(String value, //
                       ComponentValue written,
                       boolean quoted) {
        String rewritten = this.rewriter.rewrite(new UrlReference(value, written.span(), quoted));

        return Objects.requireNonNull(rewritten,
                                      "the rewriter returned null; return the reference's value to decline");
    }

    /**
     * Applies {@code step} to every item and copies the list only when an item changed.
     *
     * @return {@code items} itself when every item came back as the same instance
     */
    private static <T extends Node> List<T> each(List<T> items, //
                                                 UnaryOperator<T> step) {
        List<T> rebuilt = null;

        for (int index = 0; index < items.size(); index++) {
            T before = items.get(index);
            T after = step.apply(before);

            if (rebuilt == null && after != before) {
                rebuilt = new ArrayList<>(items.size());
                rebuilt.addAll(items.subList(0, index));
            }

            if (rebuilt != null) {
                rebuilt.add(after);
            }
        }

        return rebuilt == null ? items : rebuilt;
    }
}
