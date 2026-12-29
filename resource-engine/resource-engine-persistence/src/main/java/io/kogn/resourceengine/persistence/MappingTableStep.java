// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

/**
 * A {@link SchemaMigrationStep} given as data: a table of IRI renames, applied to the predicate and
 * the object of every triple of the content graph. Subjects are left alone - a resource is named by
 * an opaque id, never by a vocabulary IRI.
 *
 * <p>The table is a UTF-8 text file: one rename per line, the old and the new absolute IRI separated
 * by white space, without angle brackets; blank lines and lines starting with {@code #} are ignored.
 * An old IRI must appear once, and no new IRI may itself be renamed in the same table. The file is
 * not Turtle on purpose: a table of retired IRIs is no ontology and must not be published as one.
 * A table may come in several parts, one per module whose vocabulary it renames; the step reads
 * them as one table, so an old IRI is renamed once across all parts.</p>
 *
 * <p><strong>Both properties on one subject.</strong> A rename can merge a property into one that
 * already holds data. When a subject carries the old and the new property, equal values collapse
 * into one; differing values keep the values of the new property and drop those of the old one,
 * unless the subject is of a class the line names after the marker {@value #OLD_WINS} - then the old
 * property's values are kept and the new property's dropped. Either way no triple with the old IRI
 * is left, and every dropped value goes into the migration report:</p>
 * <pre>
 * https://example.org/old#position  https://example.org/core#position  old-wins  https://example.org/old#Step
 * </pre>
 */
public final class MappingTableStep implements SchemaMigrationStep {

    /** The marker after which a table line names the classes whose subjects keep the old value. */
    public static final String OLD_WINS = "old-wins";

    private static final int OLD_COLUMN = 0;
    private static final int NEW_COLUMN = 1;
    private static final int MARKER_COLUMN = 2;
    private static final int FIRST_CLASS_COLUMN = 3;
    private static final int RENAME_COLUMNS = 2;

    private final String id;
    private final Map<String, String> renames;
    private final Map<String, Set<String>> oldWins;
    private final RDF rdf = new SimpleRdf();

    /**
     * @param id      the step id
     * @param renames old IRI to new IRI
     */
    public MappingTableStep(String id, Map<String, String> renames) {
        this(id, renames, Map.of());
    }

    /**
     * @param id      the step id
     * @param renames old IRI to new IRI
     * @param oldWins old IRI to the classes whose subjects keep the old property's values when they
     *                carry the new property too
     */
    public MappingTableStep(String id, Map<String, String> renames,
            Map<String, Set<String>> oldWins) {
        this.id = Objects.requireNonNull(id, "id");
        Objects.requireNonNull(renames, "renames");
        Objects.requireNonNull(oldWins, "oldWins");
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            requireAbsolute(id, rename.getKey());
            requireAbsolute(id, rename.getValue());
            if (renames.containsKey(rename.getValue())) {
                throw new IllegalArgumentException("migration step " + id + ": " + rename.getValue()
                        + " is renamed to and renamed away in the same table");
            }
        }
        for (Map.Entry<String, Set<String>> line : oldWins.entrySet()) {
            if (!renames.containsKey(line.getKey())) {
                throw new IllegalArgumentException("migration step " + id + ": " + line.getKey()
                        + " names classes that keep its value, but is not renamed");
            }
            line.getValue().forEach(type -> requireAbsolute(id, type));
        }
        this.renames = Map.copyOf(renames);
        this.oldWins = oldWins.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, line -> Set.copyOf(line.getValue())));
    }

    /**
     * Reads a table from one classpath resource.
     *
     * @param id       the step id
     * @param loader   the class loader the resource is read through
     * @param resource the resource name, without a leading slash
     * @return the step
     */
    public static MappingTableStep read(String id, ClassLoader loader, String resource) {
        return read(id, loader, List.of(resource));
    }

    /**
     * Reads a table from several classpath resources, as one table - one part per module whose
     * vocabulary it renames. A missing part fails, so no daemon runs the step with a part left out.
     *
     * @param id        the step id
     * @param loader    the class loader the resources are read through
     * @param resources the resource names, without a leading slash
     * @return the step
     */
    public static MappingTableStep read(String id, ClassLoader loader, List<String> resources) {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(resources, "resources");
        if (resources.isEmpty()) {
            throw new IllegalArgumentException("migration step " + id + ": no table named");
        }
        Map<String, String> renames = new LinkedHashMap<>();
        Map<String, Set<String>> oldWins = new LinkedHashMap<>();
        for (String resource : resources) {
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in == null) {
                    throw new IllegalStateException("migration step " + id + ": table " + resource + " not found");
                }
                parse(id, resource, in, renames, oldWins);
            } catch (IOException e) {
                throw new UncheckedIOException("migration step " + id + ": cannot read " + resource, e);
            }
        }
        return new MappingTableStep(id, renames, oldWins);
    }

    private static void parse(String id, String table, InputStream in,
            Map<String, String> renames, Map<String, Set<String>> oldWins) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        int number = 0;
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            number++;
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String[] columns = trimmed.split("\\s+");
            boolean plain = columns.length == RENAME_COLUMNS;
            boolean withClasses = columns.length > FIRST_CLASS_COLUMN && OLD_WINS.equals(columns[MARKER_COLUMN]);
            if (!plain && !withClasses) {
                throw new IllegalStateException("migration step " + id + ": " + table + " line " + number
                        + ": expected an old and a new IRI, optionally followed by '" + OLD_WINS
                        + "' and class IRIs, got '" + trimmed + "'");
            }
            if (renames.putIfAbsent(columns[OLD_COLUMN], columns[NEW_COLUMN]) != null) {
                throw new IllegalStateException("migration step " + id + ": " + table + " line " + number
                        + ": " + columns[OLD_COLUMN] + " is renamed twice");
            }
            if (withClasses) {
                oldWins.put(columns[OLD_COLUMN], new LinkedHashSet<>(
                        List.of(columns).subList(FIRST_CLASS_COLUMN, columns.length)));
            }
        }
    }

    /** @return old IRI to new IRI */
    public Map<String, String> renames() {
        return renames;
    }

    /** @return old IRI to the classes whose subjects keep the old property's values */
    public Map<String, Set<String>> oldWins() {
        return oldWins;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        renames.forEach((oldIri, newIri) -> resolveBothOnOneSubject(work, content, oldIri, newIri));
        List<Triple> affected = new ArrayList<>();
        content.stream()
                .filter(triple -> renames.containsKey(triple.getPredicate().getIRIString())
                        || triple.getObject() instanceof IRI object && renames.containsKey(object.getIRIString()))
                .forEach(affected::add);
        for (Triple triple : affected) {
            content.remove(triple);
            content.add(triple.getSubject(), rename(triple.getPredicate()), rename(triple.getObject()));
        }
    }

    /**
     * Where a subject carries both the old and the new property, leaves only the values that win
     * under the new property; the triples of the old property are removed.
     */
    private void resolveBothOnOneSubject(Work work, Graph content, String oldIri,
            String newIri) {
        IRI oldProperty = rdf.createIRI(oldIri);
        IRI newProperty = rdf.createIRI(newIri);
        Set<BlankNodeOrIRI> subjects = content.stream(null, oldProperty, null)
                .map(Triple::getSubject)
                .filter(subject -> content.stream(subject, newProperty, null).findAny().isPresent())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (BlankNodeOrIRI subject : subjects) {
            Set<RDFTerm> oldValues = values(content, subject, oldProperty);
            Set<RDFTerm> newValues = values(content, subject, newProperty);
            content.stream(subject, oldProperty, null).toList().forEach(content::remove);
            if (oldValues.equals(newValues)) {
                continue;
            }
            boolean keepOld = isOfClassKeepingOld(content, subject, oldIri);
            Set<RDFTerm> dropped = keepOld ? newValues : oldValues;
            Set<RDFTerm> kept = keepOld ? oldValues : newValues;
            content.stream(subject, newProperty, null).toList().forEach(content::remove);
            kept.forEach(value -> content.add(subject, newProperty, value));
            work.note(subject.ntriplesString() + " carried <" + oldIri + "> and <" + newIri
                    + "> with differing values; kept " + describe(kept) + " from <"
                    + (keepOld ? oldIri : newIri) + ">, dropped " + describe(dropped));
        }
    }

    private Set<RDFTerm> values(Graph content, BlankNodeOrIRI subject, IRI property) {
        return content.stream(subject, property, null)
                .map(triple -> rename(triple.getObject()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private boolean isOfClassKeepingOld(Graph content, BlankNodeOrIRI subject, String oldIri) {
        Set<String> classes = oldWins.getOrDefault(oldIri, Set.of());
        if (classes.isEmpty()) {
            return false;
        }
        return content.stream(subject, VocabRdf.TYPE, null)
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .map(IRI::getIRIString)
                .anyMatch(type -> classes.stream().anyMatch(listed -> listed.equals(type)
                        || type.equals(renames.get(listed))));
    }

    private static String describe(Set<RDFTerm> values) {
        return values.stream().map(RDFTerm::ntriplesString).sorted().collect(Collectors.joining(", "));
    }

    private IRI rename(IRI iri) {
        String renamed = renames.get(iri.getIRIString());
        return renamed == null ? iri : rdf.createIRI(renamed);
    }

    private RDFTerm rename(RDFTerm term) {
        return term instanceof IRI iri ? rename(iri) : term;
    }

    private static void requireAbsolute(String id, String iri) {
        boolean absolute;
        try {
            absolute = URI.create(iri).isAbsolute();
        } catch (IllegalArgumentException e) {
            absolute = false;
        }
        if (!absolute) {
            throw new IllegalArgumentException("migration step " + id + ": '" + iri + "' is no absolute IRI");
        }
    }
}
