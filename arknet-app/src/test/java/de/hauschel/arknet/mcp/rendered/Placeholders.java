// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.rendered;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Replaces what the system makes up anew on every run by placeholders, and nothing else: history times, version
 * ids, UUIDs (in the names of children, blank nodes and the dataset) and the hashes the report makes of those.
 * One instance covers all answers of one dataset, so the same value has the same placeholder in every answer and
 * two values never share one.
 *
 * <p>Times are numbered in their order, so a wrong or swapped time still shows. Everything else is numbered as
 * it first appears.</p>
 */
final class Placeholders {

    private static final Pattern TIME =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?Z");

    private static final Pattern VERSION = Pattern.compile("ni:///sha3-256;[A-Za-z0-9_-]{43}");

    private static final Pattern UUID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** The hash a report page ends an anchor with, where it is one of an IRI or a blank node holding a UUID. */
    private static final Pattern ANCHOR_HASH =
            Pattern.compile("(\\br-[A-Za-z0-9-]*\\{uuid-\\d+}(?:-\\d+)?-)[0-9a-f]{16}\\b");

    private final Map<String, String> times = new LinkedHashMap<>();
    private final Map<String, String> versions = new LinkedHashMap<>();
    private final Map<String, String> uuids = new LinkedHashMap<>();

    /**
     * @param answers every answer of the dataset, since only all of them give the order of the times
     */
    Placeholders(final Collection<String> answers) {
        final TreeSet<Instant> instants = new TreeSet<>();
        answers.forEach(answer -> TIME.matcher(answer).results().map(MatchResult::group).map(Instant::parse)
                .forEach(instants::add));
        final List<Instant> ordered = List.copyOf(instants);
        for (int index = 0; index < ordered.size(); index++) {
            times.put(ordered.get(index).toString(), "{time-" + (index + 1) + "}");
        }
    }

    /**
     * @param answer one answer
     * @return the answer with placeholders
     */
    String in(final String answer) {
        final String timed = TIME.matcher(answer)
                .replaceAll(match -> times.get(Instant.parse(match.group()).toString()));
        final String versioned = numbered(timed, VERSION, versions, "version");
        return ANCHOR_HASH.matcher(numbered(versioned, UUID, uuids, "uuid")).replaceAll("$1{hash}");
    }

    private static String numbered(final String text, final Pattern pattern, final Map<String, String> known,
            final String name) {
        return pattern.matcher(text).replaceAll(match -> known.computeIfAbsent(match.group(),
                any -> "{" + name + "-" + (known.size() + 1) + "}"));
    }
}
