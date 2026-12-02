// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SpecificationTextsTest {

    @Test
    void allFixedTextsExistInBothLanguages() {
        for (final SpecificationTexts text : SpecificationTexts.values()) {
            assertThat(text.in(true)).as(text.name()).isNotBlank();
            assertThat(text.in(false)).as(text.name()).isNotBlank();
        }
    }
}
