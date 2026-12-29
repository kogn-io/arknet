// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The migration steps a daemon knows, in the order they run, and the ids of the steps it no longer
 * carries.
 *
 * <p><strong>Found, not listed.</strong> Every module that brings steps ships a
 * {@value #INDEX} on its classpath; {@link #fromClasspath} reads every such index the class loader
 * sees, so a module on the daemon's classpath takes part without a line in the composition root.
 * One line per step, blank lines and lines starting with {@code #} ignored:</p>
 * <ul>
 *   <li>{@code <id> table <resource> [<resource> ...]} - a {@link MappingTableStep} read from the
 *       classpath resources (no leading slash), several of them read as one table;</li>
 *   <li>{@code <id> java <class>} - a {@link SchemaMigrationStep} class with a public no-argument
 *       constructor, whose {@link SchemaMigrationStep#id()} must equal {@code <id>};</li>
 *   <li>{@code <id> retired} - a step whose code is gone. A dataset that recorded it is not refused
 *       for it, and it never runs again. A dataset that holds data and lacks it is refused: its data
 *       is in a form no step of this daemon brings forward, and only an earlier version that still
 *       carries the step can migrate it.</li>
 * </ul>
 *
 * <p><strong>Order.</strong> An id starts with a four-digit sequence number and a hyphen
 * ({@code 0120-actor-namespace}); steps run in the lexical order of their ids, whichever index names
 * them and in whatever order the class loader returns the indices. The number is what places a step
 * before or after a step of another module, so no two ids, retired or not, share a number. An id
 * named twice, two ids with one number, an id outside this grammar or a line
 * of another form fails the daemon start - a broken index is a build defect, not a state of a
 * store.</p>
 */
public final class SchemaMigrationSteps {

    /** The classpath name under which a module lists its migration steps. */
    public static final String INDEX = "META-INF/resource-engine/migration.index";

    private static final int SEQUENCE_DIGITS = 4;
    private static final Pattern ID = Pattern.compile("[0-9]{" + SEQUENCE_DIGITS + "}-[a-z0-9][a-z0-9.-]*");

    private final List<SchemaMigrationStep> steps;
    private final Set<String> retired;

    private SchemaMigrationSteps(Collection<SchemaMigrationStep> steps, Collection<String> retired) {
        List<SchemaMigrationStep> ordered = new ArrayList<>(steps);
        ordered.sort(Comparator.comparing(SchemaMigrationStep::id));
        Map<String, String> idByNumber = new HashMap<>();
        for (SchemaMigrationStep step : ordered) {
            claim(idByNumber, step.id());
        }
        for (String id : retired) {
            claim(idByNumber, id);
        }
        this.steps = List.copyOf(ordered);
        this.retired = Collections.unmodifiableSet(new TreeSet<>(retired));
    }

    /**
     * Explicit steps, for a test.
     *
     * @param steps   the steps that run
     * @param retired the ids of steps no longer carried
     * @return the registry
     */
    public static SchemaMigrationSteps of(Collection<SchemaMigrationStep> steps, Collection<String> retired) {
        return new SchemaMigrationSteps(Objects.requireNonNull(steps, "steps"),
                Objects.requireNonNull(retired, "retired"));
    }

    /**
     * Every step the indices on the class loader's classpath name.
     *
     * @param loader the class loader
     * @return the registry
     */
    public static SchemaMigrationSteps fromClasspath(ClassLoader loader) {
        Objects.requireNonNull(loader, "loader");
        List<SchemaMigrationStep> steps = new ArrayList<>();
        List<String> retired = new ArrayList<>();
        try {
            Enumeration<URL> indices = loader.getResources(INDEX);
            while (indices.hasMoreElements()) {
                URL index = indices.nextElement();
                try (InputStream in = index.openStream()) {
                    readIndex(loader, index, in, steps, retired);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the migration step indices " + INDEX, e);
        }
        return new SchemaMigrationSteps(steps, retired);
    }

    private static void readIndex(ClassLoader loader, URL index, InputStream in, List<SchemaMigrationStep> steps,
            List<String> retired) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        int number = 0;
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            number++;
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String[] columns = trimmed.split("\\s+");
            String where = index + " line " + number;
            if (columns.length == 2 && columns[1].equals("retired")) {
                retired.add(columns[0]);
            } else if (columns.length >= 3 && columns[1].equals("table")) {
                steps.add(MappingTableStep.read(columns[0], loader,
                        List.of(columns).subList(2, columns.length)));
            } else if (columns.length == 3 && columns[1].equals("java")) {
                steps.add(instantiate(loader, columns[0], columns[2], where));
            } else {
                throw new IllegalStateException(where + ": expected '<id> table <resource>...', '<id> java <class>'"
                        + " or '<id> retired', got '" + trimmed + "'");
            }
        }
    }

    private static SchemaMigrationStep instantiate(ClassLoader loader, String id, String className, String where) {
        SchemaMigrationStep step;
        try {
            Object instance = Class.forName(className, true, loader).getConstructor().newInstance();
            if (!(instance instanceof SchemaMigrationStep migrationStep)) {
                throw new IllegalStateException(where + ": " + className + " is no SchemaMigrationStep");
            }
            step = migrationStep;
        } catch (ClassNotFoundException | NoSuchMethodException | InstantiationException | IllegalAccessException
                | InvocationTargetException e) {
            throw new IllegalStateException(where + ": cannot create " + className + ": " + e, e);
        }
        if (!id.equals(step.id())) {
            throw new IllegalStateException(where + ": " + className + " has the id " + step.id() + ", not " + id);
        }
        return step;
    }

    /** An id and its sequence number are each taken once, by a step or a retired id. */
    private static void claim(Map<String, String> idByNumber, String id) {
        requireId(id);
        String number = id.substring(0, SEQUENCE_DIGITS);
        String earlier = idByNumber.putIfAbsent(number, id);
        if (earlier == null) {
            return;
        }
        if (earlier.equals(id)) {
            throw new IllegalStateException("migration step " + id + " is named twice");
        }
        throw new IllegalStateException("migration steps " + earlier + " and " + id + " share the sequence number "
                + number + "; their order would be decided by the rest of the id");
    }

    private static void requireId(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalStateException("'" + id + "' is no migration step id: a four-digit sequence number,"
                    + " a hyphen, then lower-case letters, digits, dots and hyphens");
        }
    }

    /** @return the steps that run, in order */
    public List<SchemaMigrationStep> steps() {
        return steps;
    }

    /** @return the ids of the steps that run, in order */
    public List<String> ids() {
        return steps.stream().map(SchemaMigrationStep::id).toList();
    }

    /** @return the ids of steps no longer carried, sorted */
    public Set<String> retired() {
        return retired;
    }

    /**
     * Whether a dataset's recorded state is one this daemon can work on: it names no step the daemon
     * knows neither as running nor as retired.
     *
     * @param applied the ids the dataset recorded
     * @return the ids the daemon does not know, sorted; empty if there are none
     */
    public Set<String> unknown(Set<String> applied) {
        Set<String> unknown = new TreeSet<>(applied);
        unknown.removeAll(ids());
        unknown.removeAll(retired);
        return unknown;
    }

    /**
     * The steps that still have to run on a dataset.
     *
     * @param applied the ids the dataset recorded
     * @return the due steps, in order
     */
    public List<SchemaMigrationStep> due(Set<String> applied) {
        return steps.stream().filter(step -> !applied.contains(step.id())).toList();
    }

    /**
     * The retired steps a dataset lacks. On a dataset that holds data they mean it is in a form this
     * daemon cannot bring forward.
     *
     * @param applied the ids the dataset recorded
     * @return the retired ids the dataset did not record, sorted
     */
    public Set<String> missingRetired(Set<String> applied) {
        Set<String> missing = new TreeSet<>(retired);
        missing.removeAll(applied);
        return missing;
    }

    /**
     * Every id a dataset that holds no data gets recorded: the due steps and the missing retired
     * ones, so a later check finds nothing missing.
     *
     * @param applied the ids the dataset recorded
     * @return the ids, sorted
     */
    public List<String> missingAll(Set<String> applied) {
        Set<String> missing = new TreeSet<>(missingRetired(applied));
        due(applied).forEach(step -> missing.add(step.id()));
        return List.copyOf(missing);
    }
}
