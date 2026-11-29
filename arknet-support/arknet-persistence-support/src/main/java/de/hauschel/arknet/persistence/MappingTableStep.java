// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * A {@link SchemaMigrationStep} given as data: a table of IRI renames, applied to the predicate and
 * the object of every triple of the content graph. Subjects are left alone - a resource is named by
 * an opaque id, never by a vocabulary IRI.
 *
 * <p>The table is a UTF-8 text file: one rename per line, the old and the new absolute IRI separated
 * by white space, without angle brackets; blank lines and lines starting with {@code #} are ignored.
 * An old IRI must appear once, and no new IRI may itself be renamed in the same table. The file is
 * not Turtle on purpose: a table of retired IRIs is no ontology and must not be published as one.</p>
 */
public final class MappingTableStep implements SchemaMigrationStep {

    private final String id;
    private final Map<String, String> renames;
    private final RDF rdf = new SimpleRdf();

    /**
     * @param id      the step id
     * @param renames old IRI to new IRI
     */
    public MappingTableStep(String id, Map<String, String> renames) {
        this.id = Objects.requireNonNull(id, "id");
        Objects.requireNonNull(renames, "renames");
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            requireAbsolute(id, rename.getKey());
            requireAbsolute(id, rename.getValue());
            if (renames.containsKey(rename.getValue())) {
                throw new IllegalArgumentException("migration step " + id + ": " + rename.getValue()
                        + " is renamed to and renamed away in the same table");
            }
        }
        this.renames = Map.copyOf(renames);
    }

    /**
     * Reads a table from a classpath resource.
     *
     * @param id       the step id
     * @param loader   the class loader the resource is read through
     * @param resource the resource name, without a leading slash
     * @return the step
     */
    public static MappingTableStep read(String id, ClassLoader loader, String resource) {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(resource, "resource");
        try (InputStream in = loader.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("migration step " + id + ": table " + resource + " not found");
            }
            return new MappingTableStep(id, parse(id, resource, in));
        } catch (IOException e) {
            throw new UncheckedIOException("migration step " + id + ": cannot read " + resource, e);
        }
    }

    private static Map<String, String> parse(String id, String resource, InputStream in) throws IOException {
        Map<String, String> renames = new LinkedHashMap<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        int number = 0;
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            number++;
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String[] columns = trimmed.split("\\s+");
            if (columns.length != 2) {
                throw new IllegalStateException("migration step " + id + ": " + resource + " line " + number
                        + ": expected an old and a new IRI, got '" + trimmed + "'");
            }
            if (renames.putIfAbsent(columns[0], columns[1]) != null) {
                throw new IllegalStateException("migration step " + id + ": " + resource + " line " + number
                        + ": " + columns[0] + " is renamed twice");
            }
        }
        return renames;
    }

    /** @return old IRI to new IRI */
    public Map<String, String> renames() {
        return renames;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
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
