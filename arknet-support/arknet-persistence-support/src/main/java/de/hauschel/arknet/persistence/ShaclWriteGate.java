// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import io.kogn.rdf.shacl.ShaclMessage;
import io.kogn.rdf.shacl.ShaclReport;
import io.kogn.rdf.shacl.ShaclResult;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.Severity;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.LocalizedLiteral;

/**
 * SHACL write-gate: rejects a candidate instance graph before persistence if it violates the
 * shapes it was built with. Shared by every bounded context's kognio-rdf out-adapter.
 *
 * <p>The gate is deliberately ignorant of <em>which</em> context it guards. Everything that
 * differs per context is constructor state, not code:</p>
 * <ul>
 *   <li>{@code shapes} - the context's SHACL shapes (possibly filtered to the node shapes the
 *       writing adapter actually owns).</li>
 *   <li>{@code axioms} + {@code options} - the ontology axioms merged into the validated data
 *       graph and whether to reason over them. This is what makes shapes fire that target a
 *       superclass or a super-property of the type the adapter asserts; an adapter whose
 *       instances already carry the targeted type passes an empty graph and
 *       {@link ValidationOptions#defaults()}.</li>
 * </ul>
 *
 * <p><strong>Technology-neutral.</strong> Depends only on the {@code io.kogn.rdf.shacl} port
 * and {@code io.kogn.rdf.terms}, never on RDF4J: the concrete {@link ShaclValidation} and the
 * loaded shapes/axioms graphs are handed in by each adapter's repository factory, which stays
 * the only RDF4J-aware collaborator. That is why this module carries no RDF4J dependency even
 * though every one of its callers does.</p>
 *
 * <p><strong>One shape, several languages.</strong> A shape may carry {@code sh:message} once
 * per language, and since {@code io.kogn.rdf} 0.2.0 every one of them reaches the caller with
 * its tag intact ({@link ShaclResult#messages()}) - the port deliberately picks none, because
 * choosing a language is policy, not RDF. The gate is where that policy lands for arknet: it
 * renders exactly one message per violation, selected by the {@link DisplayLocale} it was
 * built with. Rendering all of them would hand a user the same complaint twice in languages
 * they did not ask for; rendering {@code messages().get(0)} would be worse still, since that
 * order is an artifact of the parse order of the shapes file and carries no meaning.</p>
 *
 * <p><strong>Validation-only asserted context.</strong>
 * {@link #enforce(ReadableGraph, ReadableGraph)} accepts a second graph of triples that are
 * merged into the validated data alongside {@code candidate} and {@code axioms}, but are never
 * persisted - the gate persists nothing to begin with; persistence remains the calling
 * adapter's job. This lets an adapter satisfy an {@code sh:class} constraint on a node that
 * belongs to a sibling graph it does not own (e.g. a term or actor referenced by IRI) without
 * copying its own candidate graph. It stays context-neutral: {@code assertedContext} is a
 * <em>parameter</em> supplied per call, not context knowledge baked into the gate - which
 * synthetic type triples to assert remains entirely the calling adapter's decision.</p>
 */
public final class ShaclWriteGate {

    private static final String SHACL = "http://www.w3.org/ns/shacl#";

    private final ShaclValidation validation;
    private final ReadableGraph shapes;
    private final ReadableGraph axioms;
    private final ValidationOptions options;
    private final DisplayLocale displayLocale;
    private final RDF rdf = new SimpleRdf();

    /**
     * Creates the gate.
     *
     * @param validation    the SHACL validation port implementation
     * @param shapes        the SHACL shapes to validate candidate graphs against
     * @param axioms        ontology axioms (e.g. {@code rdfs:subClassOf} /
     *                      {@code subPropertyOf}) merged into the validated data graph so that
     *                      shapes targeting a superclass fire (an empty graph if no axioms are
     *                      needed)
     * @param options       validation options (e.g. whether to reason over {@code axioms})
     * @param displayLocale the language a rejected write is reported in, when the violated
     *                      shape carries its {@code sh:message} in more than one language
     */
    public ShaclWriteGate(ShaclValidation validation, ReadableGraph shapes, ReadableGraph axioms,
            ValidationOptions options, DisplayLocale displayLocale) {
        this.validation = Objects.requireNonNull(validation, "validation");
        this.shapes = Objects.requireNonNull(shapes, "shapes");
        this.axioms = Objects.requireNonNull(axioms, "axioms");
        this.options = Objects.requireNonNull(options, "options");
        this.displayLocale = Objects.requireNonNull(displayLocale, "displayLocale");
    }

    /**
     * The properties whose object the shapes require to be another resource: the {@code sh:path}
     * of every property shape carrying {@code sh:nodeKind sh:IRI} or an {@code sh:class}. Read off
     * the shapes this gate validates against, so it follows them rather than a list kept by hand.
     *
     * @return the property IRIs
     */
    public Set<String> objectProperties() {
        IRI path = rdf.createIRI(SHACL + "path");
        IRI nodeKind = rdf.createIRI(SHACL + "nodeKind");
        IRI iriKind = rdf.createIRI(SHACL + "IRI");
        IRI shaclClass = rdf.createIRI(SHACL + "class");
        Set<String> properties = new TreeSet<>();
        shapes.stream(null, path, null).forEach(shape -> {
            boolean pointsAtResource = shapes.stream(shape.getSubject(), nodeKind, iriKind).findAny().isPresent()
                    || shapes.stream(shape.getSubject(), shaclClass, null).findAny().isPresent();
            if (pointsAtResource && shape.getObject() instanceof IRI property) {
                properties.add(property.getIRIString());
            }
        });
        return Collections.unmodifiableSet(properties);
    }

    /**
     * Validates the candidate graph against the SHACL shapes and rejects it if it does not
     * conform.
     *
     * @param candidate the instance graph about to be persisted
     * @throws WriteConstraintViolationException if the candidate violates the shapes
     */
    public void enforce(ReadableGraph candidate) {
        Objects.requireNonNull(candidate, "candidate");
        enforce(candidate, rdf.createGraph());
    }

    /**
     * Validates the candidate graph together with a validation-only asserted context against
     * the SHACL shapes and rejects it if it does not conform.
     *
     * @param candidate       the instance graph about to be persisted
     * @param assertedContext additional triples merged into the validated data for this call
     *                        only - never persisted (e.g. type triples for nodes the candidate
     *                        references but does not itself own)
     * @throws WriteConstraintViolationException if the merged data violates the shapes
     */
    public void enforce(ReadableGraph candidate, ReadableGraph assertedContext) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(assertedContext, "assertedContext");

        List<String> violations = violations(candidate, assertedContext);
        if (!violations.isEmpty()) {
            throw new WriteConstraintViolationException(String.join("; ", violations));
        }
    }

    /**
     * Validates the candidate graph together with a validation-only asserted context against
     * the SHACL shapes and reports each violation on its own, rendered as
     * {@link #enforce(ReadableGraph, ReadableGraph)} renders it; warnings and infos are left out.
     *
     * @param candidate       the instance graph to check
     * @param assertedContext additional triples merged into the validated data for this call only
     * @return one message per violation, empty if the merged data conforms
     */
    public List<String> violations(ReadableGraph candidate, ReadableGraph assertedContext) {
        return focusedViolations(candidate, assertedContext).stream().map(Violation::description).toList();
    }

    /**
     * {@link #violations} with the focus node of each violation, so a caller that validates several
     * resources at once can tell which one a violation belongs to.
     *
     * @param candidate       the instance graph to check
     * @param assertedContext additional triples merged into the validated data for this call only
     * @return one entry per violation, empty if the merged data conforms
     */
    public List<Violation> focusedViolations(ReadableGraph candidate, ReadableGraph assertedContext) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(assertedContext, "assertedContext");

        Graph data = rdf.createGraph();
        candidate.stream().forEach(data::add);
        assertedContext.stream().forEach(data::add);
        axioms.stream().forEach(data::add);

        ShaclReport report = validation.validate(data, shapes, options);
        if (report.conforms()) {
            return List.of();
        }
        return report.results().stream()
                .filter(result -> result.severity() == Severity.VIOLATION)
                .map(result -> new Violation(result.focusNode(), describe(result)))
                .toList();
    }

    /**
     * One violation of the shapes.
     *
     * @param focusNode   the node the violated shape was checked on
     * @param description the violation as {@link #enforce(ReadableGraph, ReadableGraph)} renders it
     */
    public record Violation(RDFTerm focusNode, String description) {
    }

    private String describe(ShaclResult result) {
        StringBuilder description = new StringBuilder("focusNode=").append(result.focusNode());
        if (result.path() != null) {
            description.append(", path=").append(result.path());
        }
        selectMessage(result).ifPresent(message -> description.append(", message=").append(message));
        return description.toString();
    }

    /**
     * Picks the one message to report from the (possibly multilingual, possibly empty) messages
     * of a result, per the {@link DisplayLocale} fallback chain. Empty exactly when the violated
     * shape carried no {@code sh:message} at all - which is legal in SHACL, and stays as silent
     * here as a {@code null} message was before.
     */
    private Optional<String> selectMessage(ShaclResult result) {
        List<LocalizedLiteral> candidates = result.messages().stream()
                .map(ShaclWriteGate::toLocalizedLiteral)
                .toList();
        return displayLocale.select(candidates).map(LocalizedLiteral::value);
    }

    private static LocalizedLiteral toLocalizedLiteral(ShaclMessage message) {
        return new LocalizedLiteral(message.text(), message.language());
    }
}
