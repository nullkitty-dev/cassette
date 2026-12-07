package dev.nullkitty.cassette.serializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import dev.nullkitty.cassette.ast.CombinatorStep;
import dev.nullkitty.cassette.ast.ComplexSelector;
import dev.nullkitty.cassette.ast.ConditionalGroupRule;
import dev.nullkitty.cassette.ast.Declaration;
import dev.nullkitty.cassette.ast.Node;
import dev.nullkitty.cassette.ast.PseudoClassSelector;
import dev.nullkitty.cassette.ast.Rule;
import dev.nullkitty.cassette.ast.SelectorList;
import dev.nullkitty.cassette.ast.SimpleSelector;
import dev.nullkitty.cassette.ast.SourceSpan;
import dev.nullkitty.cassette.ast.StyleRule;
import dev.nullkitty.cassette.ast.Stylesheet;
import dev.nullkitty.cassette.diagnostics.Diagnostic;
import dev.nullkitty.cassette.text.Ascii;

/**
 * Rewrites a nested stylesheet into a flat one: every style rule at the top level (or
 * directly inside a group rule), every selector absolute.
 *
 * <p>Three things happen here:
 *
 * <ul>
 *   <li><b>Selectors are absolutized</b> against the enclosing rule, {@link NestingExpander}
 *       does that part.</li>
 *   <li><b>A rule is split where a nested rule interrupts its declarations.</b>
 *       {@code .a { color: red; .b { } background: blue }} becomes three rules, in that
 *       order, because a declaration written after a nested rule cascades after it and
 *       hoisting it back up would change which one wins.</li>
 *   <li><b>A nested group rule is hoisted out</b> and its contents wrapped in the parent's
 *       selector: {@code .a { @media print { color: red } }} becomes
 *       {@code @media print { .a { color: red } }}. {@code @scope} is the exception.</li>
 * </ul>
 *
 * <p>Two kinds of at-rule stay inside the style rule they were written in, under its flattened
 * selector, so the result can still hold an at-rule inside a style rule. {@code @scope} stays
 * because its prelude is relative to that rule, though the rules inside it are flattened. An
 * at-rule this parser keeps opaque stays because nothing here can tell whether it depends on
 * the selector, and a preprocessor's {@code @apply} does. Hoisting either would drop the selector.
 *
 * <p>What does not happen: a group rule nested inside another group rule stays nested. Merging
 * {@code @media} conditions means evaluating media queries, which this library does not parse, and
 * every engine that understands {@code @media} at all has understood nested ones since CSS 2.1. A
 * top-level {@code &} is also left alone, since it has no parent to stand for and rewriting it
 * would be a guess about what the embedding document means by it.
 *
 * <p>Flattening multiplies selectors: a rule with two selectors nested in a rule with two has
 * four, and thirty such levels have a billion. A rule whose flattened selector list would hold
 * more than {@value #MAX_SELECTORS} selectors is dropped, with everything nested in it, and
 * reported as an error.
 *
 * <p>Tree in, tree out, like {@link Optimizer}. {@link CssSerializer} runs this itself under
 * {@link NestingMode#FLATTEN}, so a direct call is for the cases where the flattened tree is the
 * result, such as serializing one parse both ways or inspecting absolutized selectors:
 *
 * <pre>{@code
 * Stylesheet ast  = CssParser.parse(bytes).ast();
 * Stylesheet flat = Flattener.flatten(ast, NestingExpansion.IS_WRAPPED);
 * }</pre>
 *
 * <p>Compute specificity on the result rather than on the input. {@code Specificity.of} counts a
 * {@code &} as zero, because its real weight is that of the enclosing rule's selector list, which
 * a node with no parent pointer cannot see. After flattening there is no {@code &} left to
 * undercount.
 *
 * @see <a href="https://www.w3.org/TR/css-nesting-1/#nesting">CSS Nesting Module Level 1 §3 Nesting
 *      Style Rules</a>
 * @see <a href="https://www.w3.org/TR/css-nesting-1/#conditionals">CSS Nesting Module Level 1 §3.3
 *      Nesting Other At-Rules</a>
 */
public final class Flattener {

    /**
     * The most selectors one flattened rule may carry, counting those inside {@code :is()}.
     *
     * <p>Far above anything written by hand or by a generator, and low enough that the rules
     * which do reach it cost kilobytes rather than the gigabytes the next few levels would.
     */
    private static final int MAX_SELECTORS = 4096;

    private final NestingExpansion expansion;

    private final Consumer<Diagnostic> diagnostics;

    private Flattener(NestingExpansion expansion, //
                      Consumer<Diagnostic> diagnostics) {
        this.expansion = expansion;
        this.diagnostics = diagnostics;
    }

    /**
     * Flattens a whole stylesheet.
     *
     * <p>The tree passed in is not modified; every node is immutable, and an untouched
     * subtree is shared with the result rather than copied.
     *
     * <p>A rule dropped for exceeding the selector budget is not reported; use the overload
     * taking a sink to hear of it.
     *
     * @param stylesheet the parsed stylesheet, nesting and all
     * @param expansion  how {@code &} is expanded
     * @return an equivalent stylesheet with no nested rules
     * @throws NullPointerException if either argument is {@code null}
     */
    public static Stylesheet flatten(Stylesheet stylesheet, //
                                     NestingExpansion expansion) {
        return flatten(stylesheet, expansion, Diagnostic.DISCARD);
    }

    /**
     * Flattens a whole stylesheet, reporting each rule it had to drop.
     *
     * <p>The only thing reported is a rule whose flattened selector list would exceed the
     * selector budget. The result is equivalent to the input in every other case.
     *
     * @param stylesheet  the parsed stylesheet, nesting and all
     * @param expansion   how {@code &} is expanded
     * @param diagnostics where a dropped rule is reported
     * @return a stylesheet with no nested rules
     * @throws NullPointerException if any argument is {@code null}
     */
    public static Stylesheet flatten(Stylesheet stylesheet, //
                                     NestingExpansion expansion,
                                     Consumer<Diagnostic> diagnostics) {
        Objects.requireNonNull(stylesheet, "stylesheet");
        Objects.requireNonNull(expansion, "expansion");
        Objects.requireNonNull(diagnostics, "diagnostics");

        Flattener flattener = new Flattener(expansion, diagnostics);
        List<Node> children = new ArrayList<>(stylesheet.children().size());
        for (Node child : stylesheet.children()) {
            flattener.child(child, null, children);
        }

        return new Stylesheet(children, stylesheet.span());
    }

    /**
     * @param parent the selector every rule emitted from here hangs off, or {@code null} at
     *               the top level of the stylesheet
     */
    private void child(Node node,
                       SelectorList parent, //
                       List<Node> out) {
        switch (node) {
            case StyleRule rule -> styleRule(rule, parent, out);

            // Reached with a scope only at the top level or inside another group rule's
            // parentless body; one nested in a style rule stays there, see inPlace.
            case ConditionalGroupRule group -> groupRule(group, isScope(group) ? null : parent, out);

            // An at-rule this parser keeps opaque cannot contain a nested style rule, and a
            // comment or a stray declaration has nothing to flatten either.
            default -> out.add(node);
        }
    }

    private void styleRule(StyleRule rule, //
                           SelectorList parent,
                           List<Node> out) {
        if (parent == null && rule.nestedRules().isEmpty()) {
            out.add(rule);
            return;
        }

        // Asked before expanding as well as after: the product is a lower bound on the
        // result, and expanding first would build the very list the budget exists to refuse.
        if (parent != null && multipliesPastBudget(parent, rule.selectors())) {
            reportBudget(rule);
            return;
        }

        SelectorList selectors =
            parent == null ? rule.selectors() : NestingExpander.absolutize(rule.selectors(), parent, this.expansion);

        if (parent != null && count(selectors, 0) > MAX_SELECTORS) {
            reportBudget(rule);
            return;
        }

        List<Node> run = new ArrayList<>();

        for (Node item : rule.body()) {
            if (leavesItsParent(item)) {
                emit(selectors, run, rule.span(), out);
                child(item, selectors, out);
            }
            else {
                run.add(inPlace(item));
            }
        }

        emit(selectors, run, rule.span(), out);
    }

    private static boolean multipliesPastBudget(SelectorList parent, //
                                                SelectorList nested) {
        return (long) parent.selectors().size() * nested.selectors().size() > MAX_SELECTORS;
    }

    /**
     * Counts the complex selectors in a list, those inside a functional pseudo-class included.
     *
     * <p>The {@code :is()} expansion keeps the top-level list short and nests the parent
     * inside every alternative instead, so the top-level size alone would miss the growth.
     * The walk stops as soon as the budget is exceeded, which bounds its own cost: a selector
     * that shares one parent many times over is exponential to walk in full.
     *
     * @param soFar the count carried in from the selectors already walked
     * @return the running count, which is past {@link #MAX_SELECTORS} if the walk stopped early
     */
    private static int count(SelectorList selectors, //
                             int soFar) {
        int counted = soFar;

        for (ComplexSelector complex : selectors.selectors()) {
            if (++counted > MAX_SELECTORS) {
                return counted;
            }

            for (CombinatorStep step : complex.steps()) {
                for (SimpleSelector simple : step.compound().simples()) {
                    if (simple instanceof PseudoClassSelector pseudo && pseudo.selectors() != null) {
                        counted = count(pseudo.selectors(), counted);

                        if (counted > MAX_SELECTORS) {
                            return counted;
                        }
                    }
                }
            }
        }

        return counted;
    }

    private void reportBudget(StyleRule rule) {
        this.diagnostics.accept(Diagnostic.error("flattening this rule needs more than "
                                                 + MAX_SELECTORS
                                                 + " selectors, so it and the rules nested in it were dropped",
                                                 rule.span()));
    }

    private void groupRule(ConditionalGroupRule group, //
                           SelectorList parent,
                           List<Node> out) {
        List<Node> body = new ArrayList<>();
        List<Node> run = new ArrayList<>();

        for (Node item : group.body()) {
            if (leavesItsParent(item)) {
                emit(parent, run, group.span(), body);
                child(item, parent, body);
            }
            else {
                run.add(inPlace(item));
            }
        }

        emit(parent, run, group.span(), body);

        out.add(new ConditionalGroupRule(group.name(), group.prelude(), body, group.span()));
    }

    /**
     * Whether flattening moves a node out of the style rule it sits in.
     *
     * <p>A nested style rule does, and so does a group rule whose block means the same around
     * the parent's selector as inside it. Everything else stays where it is, under the
     * flattened selector, because its meaning depends on that selector in a way this library
     * cannot rewrite: {@code @scope}, whose prelude is relative to the parent, and any
     * at-rule kept opaque, such as a preprocessor's {@code @apply}.
     */
    private static boolean leavesItsParent(Node item) {
        return item instanceof StyleRule || item instanceof ConditionalGroupRule group && isScope(group) == false;
    }

    /**
     * The node as it stays inside its parent: a scope with its own contents flattened.
     *
     * <p>Rules inside {@code @scope} start again with no parent. A top-level {@code &} there
     * stands for the scope root, and the flattener leaves a top-level {@code &} alone.
     */
    private Node inPlace(Node item) {
        if (item instanceof ConditionalGroupRule scope) {
            List<Node> flattened = new ArrayList<>(1);
            groupRule(scope, null, flattened);

            return flattened.getFirst();
        }

        return item;
    }

    private static boolean isScope(ConditionalGroupRule group) {
        return Ascii.equalsIgnoreCase(group.name(), "scope");
    }

    /**
     * Writes out one run of declarations as a rule, and clears it.
     *
     * <p>A run of nothing but comments produces no rule; there is no selector they belong
     * to, so they are emitted where they stood.
     */
    private void emit(SelectorList selectors, //
                      List<Node> run,
                      SourceSpan span,
                      List<Node> out) {
        if (run.isEmpty()) {
            return;
        }

        if (selectors == null || !declares(run)) {
            out.addAll(run);
        }
        else {
            out.add(new StyleRule(selectors, List.copyOf(run), span));
        }

        run.clear();
    }

    /**
     * Whether a run holds anything a rule would be built for: a declaration, or an at-rule
     * that stays under the selector.
     *
     * <p>An indexed loop rather than a stream, and behind the {@code selectors == null}
     * short circuit rather than beside it: this runs once per run of declarations per
     * flattened rule, and a stream pipeline allocated there is a pipeline allocated for
     * every rule in the sheet.
     */
    private static boolean declares(List<Node> run) {
        for (int index = 0; index < run.size(); index++) {
            if (run.get(index) instanceof Declaration || run.get(index) instanceof Rule) {
                return true;
            }
        }

        return false;
    }
}
