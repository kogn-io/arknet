// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.rendered;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The answers of one dataset in the order they were asked for, each kept for the file it belongs to. */
final class Transcript {

    /** Starts the line that names a call. */
    static final String CALL = "==== ";

    private record Answer(String file, String heading, String text) {
    }

    private final List<Answer> answers = new ArrayList<>();

    /** Adds the answer of a call to a file that holds many of them. */
    void add(final String file, final String call, final String text) {
        answers.add(new Answer(file, CALL + call + "\n", text + "\n"));
    }

    /** Adds a page, which is a file of its own, exactly as it was served. */
    void addPage(final String file, final String text) {
        answers.add(new Answer(file, "", text));
    }

    /** @return the content by file name, with {@link Placeholders} */
    Map<String, String> files() {
        final Placeholders placeholders = new Placeholders(answers.stream().map(Answer::text).toList());
        final Map<String, String> files = new LinkedHashMap<>();
        answers.forEach(answer -> files.merge(answer.file(), answer.heading() + placeholders.in(answer.text()),
                String::concat));
        return files;
    }
}
