// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.dataset.application.port.in.AdoptDataset;
import io.kogn.resourceengine.dataset.application.port.in.AttachAnchor;
import io.kogn.resourceengine.dataset.application.port.in.DeleteDataset;
import io.kogn.resourceengine.dataset.application.port.in.ListAdoptableDatasets;
import io.kogn.resourceengine.dataset.application.port.in.ListDatasets;
import io.kogn.resourceengine.dataset.application.port.in.RegisterDataset;
import io.kogn.resourceengine.dataset.application.port.in.RenameDataset;
import io.kogn.resourceengine.dataset.application.port.in.ResolveDataset;
import io.kogn.resourceengine.dataset.application.port.in.UpdateDataset;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.mcpsupport.FieldLanguageLookup;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;

/**
 * Scaffold-level check that the adapter declares exactly the seven dataset tools, resolves the
 * caller's own dataset from its transport-context anchor rather than from any derived {@link
 * DatasetResolver} workspace, and never turns an unknown-anchor situation into a silent default.
 */
class DatasetMcpToolsTest {

    /**
     * The stale-translation signal over an empty store (kogn-io/arknet#474): every test that sets
     * up no language inventory keeps the answer it always had, because a field that carries no
     * other language has nothing to report.
     */
    private static final StaleTranslationHint NO_TRANSLATIONS = hints(Map.of());

    /** A lookup answering the same field-to-tags inventory for every resource. */
    private static StaleTranslationHint hints(Map<String, Set<String>> byField) {
        return new StaleTranslationHint(new FieldLanguageLookup() {
            @Override
            public Map<String, Set<String>> ofResource(DatasetKey datasetKey, String code) {
                return byField;
            }

            @Override
            public Map<String, Set<String>> ofDatasetRegistration(String datasetLabel) {
                return byField;
            }
        });
    }

    private final FakeRegisterDataset registerDataset = new FakeRegisterDataset();
    private final FakeAttachAnchor attachAnchor = new FakeAttachAnchor();
    private final FakeRenameDataset renameDataset = new FakeRenameDataset();
    private final FakeUpdateDataset updateDataset = new FakeUpdateDataset();
    private final FakeDeleteDataset deleteDataset = new FakeDeleteDataset();
    private final FakeListDatasets listDatasets = new FakeListDatasets();
    private final FakeAdoptDataset adoptDataset = new FakeAdoptDataset();
    private final FakeListAdoptableDatasets listAdoptable = new FakeListAdoptableDatasets();
    private final FakeResolveDataset resolveDataset = new FakeResolveDataset();
    private final DatasetMcpTools adapter = new DatasetMcpTools(registerDataset, adoptDataset,
            attachAnchor, renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset, NO_TRANSLATIONS);

    @Test
    void declaresTheSevenDatasetTools() {
        final List<String> names = Arrays.stream(adapter.getClass().getDeclaredMethods())
                .map(m -> m.getAnnotation(McpTool.class))
                .filter(a -> a != null)
                .map(McpTool::name)
                .toList();

        assertEquals(7, names.size());
        assertTrue(names.containsAll(List.of("dataset_add", "dataset_adopt", "dataset_attach_anchor",
                "dataset_rename", "dataset_update", "dataset_delete", "dataset_list")));
    }

    @Test
    void rejectsNullInPort() {
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                null, adoptDataset, attachAnchor, renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, null, attachAnchor, renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, null, renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, null, updateDataset, deleteDataset, listDatasets, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, renameDataset, null, deleteDataset, listDatasets, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, renameDataset, updateDataset, null, listDatasets,
                listAdoptable, resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, renameDataset, updateDataset, deleteDataset, null, listAdoptable,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, renameDataset, updateDataset, deleteDataset, listDatasets, null,
                resolveDataset, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new DatasetMcpTools(
                registerDataset, adoptDataset, attachAnchor, renameDataset, updateDataset, deleteDataset, listDatasets,
                listAdoptable, null, NO_TRANSLATIONS));
    }

    @Test
    void adoptPassesTheDatasetIdLabelAndContextAnchorThrough() {
        final String rendered =
                adapter.adopt(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "arknet", null, null);

        assertEquals(new DatasetKey("arknet"), adoptDataset.lastDatasetKey);
        assertEquals("arknet", adoptDataset.lastLabel);
        assertEquals(new Anchor("/home/f/DEV/arknet", AnchorType.PATH), adoptDataset.lastAnchor);
        assertTrue(rendered.contains("arknet"), rendered);
    }

    /**
     * Adoption without any anchor must fail, and the message must point at {@code dataset_adopt}'s
     * own parameter - sending such a caller to {@code dataset_add} would have it create a second,
     * empty dataset beside the very data it is trying to reach.
     */
    @Test
    void adoptWithoutAnyAnchorFailsAndPointsAtItsOwnParameter() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.adopt(contextWithOrigin(null), "arknet", "arknet", null, null));

        assertTrue(ex.getMessage().contains("dataset_adopt"), ex.getMessage());
        assertTrue(ex.getMessage().contains("'anchor'"), ex.getMessage());
    }

    /**
     * The adoptable datasets are rendered by {@code dataset_list} itself: a caller asking what
     * exists should not have to know that "registered" and "present in the store" can differ
     * before it can find out that they do.
     */
    @Test
    void listRendersUnregisteredDatasetsAlongsideTheRegisteredDatasets() {
        listDatasets.all = List.of(new Dataset(new DatasetKey("p-1"), "registered",
                List.of(new Anchor("/home/f/registered", AnchorType.PATH))));
        listAdoptable.all = List.of(new DatasetKey("arknet"), new DatasetKey("second-project"));

        final String rendered = adapter.list();

        assertTrue(rendered.contains("registered"), rendered);
        assertTrue(rendered.contains("Unregistered datasets"), rendered);
        assertTrue(rendered.contains("arknet"), rendered);
        assertTrue(rendered.contains("second-project"), rendered);
    }

    /** Nothing left to adopt means no section at all, so the listing stays quiet once migrated. */
    @Test
    void listOmitsTheUnregisteredSectionWhenThereIsNothingToAdopt() {
        listDatasets.all = List.of(new Dataset(new DatasetKey("p-1"), "registered",
                List.of(new Anchor("/home/f/registered", AnchorType.PATH))));

        assertTrue(!adapter.list().contains("Unregistered datasets"), adapter.list());
    }

    @Test
    void addPassesLabelAndTheContextAnchorAsPathThrough() {
        final String rendered =
                adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null, null, null, null, null);

        assertEquals("arknet", registerDataset.lastLabel);
        assertEquals(new Anchor("/home/f/DEV/arknet", AnchorType.PATH), registerDataset.lastAnchor);
        assertTrue(rendered.contains("arknet"), rendered);
    }

    @Test
    void addWithAnExplicitAnchorParameterUsesItInsteadOfTheContextAnchor() {
        adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "https://example.org/arknet", "url",
                null, null, null, null);

        assertEquals(new Anchor("https://example.org/arknet", AnchorType.URL), registerDataset.lastAnchor);
    }

    @Test
    void addWithoutAContextAnchorAndWithoutAnExplicitAnchorParameterFailsInsteadOfDefaulting() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.add(null, "arknet", null, null, null, null, null, null));

        assertTrue(ex.getMessage().contains("dataset_add"), ex.getMessage());
    }

    /** {@code dataset_add}'s new description/language/defaultLanguage arguments pass straight through. */
    @Test
    void addPassesDescriptionLanguageAndDefaultLanguageThrough() {
        adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null,
                "Ein Beispielprojekt.", "de", "de", List.of("de", "en"));

        assertEquals("Ein Beispielprojekt.", registerDataset.lastDescription);
        assertEquals("de", registerDataset.lastDescriptionLanguage);
        assertEquals("de", registerDataset.lastDefaultLanguage);
        assertEquals(List.of("de", "en"), registerDataset.lastMaintainedLanguages,
                "the maintained set travels through the same tool call, not through a second one");
    }

    @Test
    void attachAnchorResolvesTheTargetDatasetFromTheContextAnchorAndAttachesTheNewOne() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);
        attachAnchor.result = new Dataset(target.id(), target.label(),
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));

        final String rendered = adapter.attachAnchor(
                contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path", null);

        assertEquals(target.id(), attachAnchor.lastDatasetKey);
        assertEquals(new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH), attachAnchor.lastAnchor);
        assertTrue(rendered.contains("arknet-wt"), rendered);
    }

    @Test
    void attachAnchorWithAnExplicitCallerAnchorResolvesTheCallerWithoutATransportContext() {
        final Anchor callerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);
        attachAnchor.result = new Dataset(target.id(), target.label(),
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));

        final String rendered = adapter.attachAnchor(
                null, "/home/f/DEV/arknet-wt", "path", "https://example.org/arknet");

        assertEquals(target.id(), attachAnchor.lastDatasetKey);
        assertEquals(new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH), attachAnchor.lastAnchor);
        assertTrue(rendered.contains("arknet-wt"), rendered);
    }

    @Test
    void attachAnchorWithBothAContextAnchorAndAnExplicitCallerAnchorPrefersTheExplicitOne() {
        final Anchor contextAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Anchor explicitCallerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Dataset fromContext = new Dataset(new DatasetKey("wrong"), "wrong", List.of(contextAnchor));
        final Dataset fromExplicit = new Dataset(new DatasetKey("p-1"), "arknet", List.of(explicitCallerAnchor));
        resolveDataset.register(contextAnchor, fromContext);
        resolveDataset.register(explicitCallerAnchor, fromExplicit);
        attachAnchor.result = fromExplicit;

        adapter.attachAnchor(contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path",
                "https://example.org/arknet");

        assertEquals(fromExplicit.id(), attachAnchor.lastDatasetKey);
    }

    @Test
    void attachAnchorWithoutAContextAnchorAndWithoutAnExplicitCallerAnchorFailsInsteadOfDefaulting() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.attachAnchor(null, "/home/f/DEV/arknet-wt", "path", null));

        assertTrue(ex.getMessage().contains("callerAnchor"), ex.getMessage());
        assertFalse(ex.getMessage().contains("dataset_add"), ex.getMessage());
    }

    @Test
    void renameOnlyChangesTheLabelOfTheDatasetResolvedFromTheContextAnchor() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);
        renameDataset.result = new Dataset(target.id(), "arknet-renamed", target.anchors());

        final String rendered = adapter.rename(contextWithOrigin("/home/f/DEV/arknet"), "arknet-renamed", null);

        assertEquals(target.id(), renameDataset.lastDatasetKey);
        assertEquals("arknet-renamed", renameDataset.lastLabel);
        assertTrue(rendered.contains("arknet-renamed"), rendered);
    }

    @Test
    void renameWithAnExplicitCallerAnchorResolvesTheCallerWithoutATransportContext() {
        final Anchor callerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);
        renameDataset.result = new Dataset(target.id(), "arknet-renamed", target.anchors());

        final String rendered =
                adapter.rename(null, "arknet-renamed", "https://example.org/arknet");

        assertEquals(target.id(), renameDataset.lastDatasetKey);
        assertEquals("arknet-renamed", renameDataset.lastLabel);
        assertTrue(rendered.contains("arknet-renamed"), rendered);
    }

    @Test
    void updateOnlyChangesDescriptionAndDefaultLanguageOfTheDatasetResolvedFromTheContextAnchor() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = new Dataset(target.id(), target.label(), target.anchors(),
                "Ein Beispielprojekt.", "de");

        final String rendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), "Ein Beispielprojekt.", "de", "de",
                List.of("de", "en"), null);

        assertEquals(target.id(), updateDataset.lastDatasetKey);
        assertEquals("Ein Beispielprojekt.", updateDataset.lastDescription);
        assertEquals("de", updateDataset.lastDescriptionLanguage);
        assertEquals("de", updateDataset.lastDefaultLanguage);
        assertEquals(List.of("de", "en"), updateDataset.lastMaintainedLanguages);
        assertTrue(rendered.contains("Ein Beispielprojekt."), rendered);
    }

    // --- Answer shapes: dataset line, list-field diff (kogn-io/arknet#597/#598) ---------------

    /**
     * Every writing tool closes its answer with the dataset it actually hit - here for each of
     * the five writing tools, rendered from the very {@link Dataset} the in-port returned rather
     * than from any session anchor (kogn-io/arknet#597).
     */
    @Test
    void everyWritingToolClosesItsAnswerWithTheDataset() {
        final String addRendered = adapter.add(
                contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null, null, null, null, null);
        assertTrue(addRendered.endsWith("\n\ndataset: arknet"), addRendered);

        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor));
        resolveDataset.register(callerAnchor, target);

        attachAnchor.result = new Dataset(target.id(), "arknet",
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));
        final String attachRendered = adapter.attachAnchor(
                contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path", null);
        assertTrue(attachRendered.endsWith("\n\ndataset: arknet"), attachRendered);

        renameDataset.result = new Dataset(target.id(), "arknet-renamed", target.anchors());
        final String renameRendered =
                adapter.rename(contextWithOrigin("/home/f/DEV/arknet"), "arknet-renamed", null);
        assertTrue(renameRendered.endsWith("\n\ndataset: arknet-renamed"), renameRendered);

        updateDataset.result = new Dataset(target.id(), "arknet", target.anchors(), "Ein Beispielprojekt.", "de");
        final String updateRendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), "Ein Beispielprojekt.", "de", "de", null, null);
        assertTrue(updateRendered.endsWith("\n\ndataset: arknet"), updateRendered);

        final String adoptRendered =
                adapter.adopt(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "arknet", null, null);
        assertTrue(adoptRendered.endsWith("\n\ndataset: arknet"), adoptRendered);
    }

    /** A read tool carries no dataset line - the signal is about writes (kogn-io/arknet#597). */
    @Test
    void listCarriesNoDatasetLine() {
        listDatasets.all = List.of(new Dataset(new DatasetKey("p-1"), "arknet",
                List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH))));

        assertTrue(!adapter.list().contains("dataset:"), adapter.list());
    }

    /**
     * {@code languages} replaces the maintained set wholesale, so a caller restating it from
     * memory silently drops what it forgot. The diff is computed from the field before and after
     * the write (kogn-io/arknet#598).
     */
    @Test
    void updateNamesWhatLeftAndWhatJoinedTheMaintainedLanguages() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                null, "de", List.of("de", "en"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = new Dataset(target.id(), target.label(), target.anchors(), null, "de",
                List.of("de", "fr"));

        final String rendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), null, null, null, List.of("de", "fr"), null);

        assertTrue(rendered.startsWith("maintainedLanguage: removed en, added fr\n"), rendered);
    }

    /** A {@code dataset_update} that leaves the maintained set alone costs no diff line. */
    @Test
    void updateStaysSilentWhenTheMaintainedLanguagesDidNotChange() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                null, "de", List.of("de", "en"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = target;

        final String rendered =
                adapter.update(contextWithOrigin("/home/f/DEV/arknet"), null, null, "de", null, null);

        assertTrue(!rendered.contains("maintainedLanguage:"), rendered);
    }

    @Test
    void listRendersEveryDatasetWithAllItsAnchorsAndItsOpaqueId() {
        listDatasets.all = List.of(
                new Dataset(new DatasetKey("id-1"), "arknet",
                        List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH),
                                new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH))),
                new Dataset(new DatasetKey("id-2"), "sample-project",
                        List.of(new Anchor("/home/f/DEV/sample-project", AnchorType.PATH))));

        final String rendered = adapter.list();

        assertTrue(rendered.contains(
                "arknet [/home/f/DEV/arknet (path), /home/f/DEV/arknet-wt (path)] (id: id-1)"), rendered);
        assertTrue(rendered.contains("sample-project [/home/f/DEV/sample-project (path)] (id: id-2)"), rendered);
    }

    @Test
    void listRendersEachAnchorSoItIsCopyablePlainAsTheDatasetAnchorParameter() {
        // Regression for issue #386: the type must not be a prefix on the copyable value, or
        // pasting the rendered anchor straight into a tool's 'datasetAnchor' parameter (which
        // expects Anchor#value alone) fails.
        final Anchor uuidAnchor = new Anchor("da82fde6-0104-4de2-95d7-4f40f3d0660f", AnchorType.UUID);
        listDatasets.all = List.of(new Dataset(new DatasetKey("id-1"), "arknet-adr-dryrun-2", List.of(uuidAnchor)));

        final String rendered = adapter.list();

        assertTrue(rendered.contains("[" + uuidAnchor.value() + " (uuid)]"), rendered);
    }

    @Test
    void listOfNoDatasetsRendersAPlaceholder() {
        assertEquals("(no datasets)", adapter.list());
    }

    @Test
    void unknownAnchorTypeFailsWithAMessageNamingTheThreeAllowedValues() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.add(null, "arknet", "some-anchor", "nonsense", null, null, null, null));

        assertTrue(ex.getMessage().contains("path"), ex.getMessage());
        assertTrue(ex.getMessage().contains("url"), ex.getMessage());
        assertTrue(ex.getMessage().contains("uuid"), ex.getMessage());
    }

    @Test
    void unknownAnchorExceptionFromResolveDatasetIsPropagatedNotSwallowedIntoAReturnString() {
        assertThrows(UnknownAnchorException.class,
                () -> adapter.rename(contextWithOrigin("/home/f/DEV/unregistered"), "new-label", null));
    }

    private static McpSyncRequestContext contextWithOrigin(final String originDir) {
        return contextWithOriginDir(originDir);
    }


    // --- stale-translation signal (kogn-io/arknet#474) ------------------------

    /**
     * Correcting the description in German says that the English one is still there from an
     * earlier write.
     */
    @Test
    void updateReportsTheOtherMaintainedLanguageTheCorrectedDescriptionStillCarries() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = target;
        final DatasetMcpTools bilingual = new DatasetMcpTools(registerDataset, adoptDataset, attachAnchor,
                renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset,
                hints(Map.of("description", Set.of("de", "en"))));

        final String rendered = bilingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "Ein Beispielprojekt.", "de", null, null, null);

        assertTrue(rendered.contains("en: description"), rendered);
    }

    /**
     * The language set compared against is the one this very call leaves in force: a call that
     * declares the set and corrects the description in the same breath is measured against the
     * set it declares, not against the one the caller had before.
     */
    @Test
    void updateComparesAgainstTheLanguageSetTheCallItselfDeclares() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = new Dataset(target.id(), target.label(), target.anchors(),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        final DatasetMcpTools bilingual = new DatasetMcpTools(registerDataset, adoptDataset, attachAnchor,
                renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset,
                hints(Map.of("description", Set.of("de", "en"))));

        final String rendered = bilingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "Ein Beispielprojekt.", "de", null, List.of("de", "en"), null);

        assertTrue(rendered.contains("en: description"), rendered);
    }

    /**
     * The second call of a two-language workflow - the field so far carries only the other
     * language, and this call adds the written one - is a translation, not a correction: the
     * variant already there is its source, and nothing is stale. The lookup must therefore see
     * the state before the write.
     */
    @Test
    void updateStaysSilentWhenTheCallAddsATranslation() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = target;
        final DatasetMcpTools bilingual = new DatasetMcpTools(registerDataset, adoptDataset, attachAnchor,
                renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset,
                new StaleTranslationHint(lookupBeforeTheWrite(Map.of("description", Set.of("de")))));

        final String rendered = bilingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "An example dataset.", "en", null, null, null);

        assertFalse(rendered.contains("stale"), rendered);
    }

    /** A dataset maintaining a single language has no other language to warn about. */
    @Test
    void updateStaysSilentForASingleLanguageDataset() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = target;
        final DatasetMcpTools monolingual = new DatasetMcpTools(registerDataset, adoptDataset, attachAnchor,
                renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset,
                hints(Map.of("description", Set.of("de", "en"))));

        final String rendered = monolingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "Ein Beispielprojekt.", "de", null, null, null);

        assertFalse(rendered.contains("stale"), rendered);
    }

    /**
     * An omitted {@code language} writes an untagged description here rather than falling back to
     * the dataset's default the way every model-writing tool does - such a call names no language
     * and so gets no signal.
     */
    @Test
    void updateStaysSilentForAnUntaggedDescription() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Dataset target = new Dataset(new DatasetKey("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveDataset.register(callerAnchor, target);
        updateDataset.result = target;
        final DatasetMcpTools bilingual = new DatasetMcpTools(registerDataset, adoptDataset, attachAnchor,
                renameDataset, updateDataset, deleteDataset, listDatasets, listAdoptable, resolveDataset,
                hints(Map.of("description", Set.of("de", "en"))));

        final String rendered = bilingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "Ein Beispielprojekt.", null, null, null, null);

        assertFalse(rendered.contains("stale"), rendered);
    }

    /**
     * A lookup answering {@code byField} as the state <em>before</em> the write - and failing the
     * test if the write has already happened when it is asked, because only that state tells a
     * correction from a translation (kogn-io/arknet#474).
     */
    private FieldLanguageLookup lookupBeforeTheWrite(final Map<String, Set<String>> byField) {
        return new FieldLanguageLookup() {
            @Override
            public Map<String, Set<String>> ofResource(final DatasetKey datasetKey, final String code) {
                assertNull(updateDataset.lastDatasetKey, "the lookup must run before the write");
                return byField;
            }

            @Override
            public Map<String, Set<String>> ofDatasetRegistration(final String datasetLabel) {
                assertNull(updateDataset.lastDatasetKey, "the lookup must run before the write");
                return byField;
            }
        };
    }

    @Test
    void deleteNamesTheDatasetExplicitlyAndPassesTheCallersOwnAnchorOnlyForTheGuard() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertEquals("arknet-plugin", deleteDataset.lastReference);
        assertEquals(List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH)), deleteDataset.lastCallerAnchors);
        assertTrue(deleteDataset.lastConfirmed);
    }

    /**
     * Both anchors a call can carry name a dataset the session may be working in - the header and
     * the {@code datasetAnchor} override - so both reach the own-dataset guard (reviews of
     * kogn-io/arknet#712).
     */
    @Test
    void deleteGuardsBothTheHeaderAndTheDatasetAnchorOverride() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true,
                "/home/f/DEV/elsewhere");

        assertEquals(List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH),
                new Anchor("/home/f/DEV/elsewhere", AnchorType.PATH)), deleteDataset.lastCallerAnchors);
    }

    @Test
    void deleteWithOnlyADatasetAnchorOverrideStillGuardsIt() {
        adapter.delete(contextWithOrigin(null), "arknet-plugin", true, "/home/f/DEV/arknet-plugin");

        assertEquals(List.of(new Anchor("/home/f/DEV/arknet-plugin", AnchorType.PATH)),
                deleteDataset.lastCallerAnchors);
    }

    /** An omitted confirmation is no confirmation. */
    @Test
    void deleteWithoutConfirmIsUnconfirmed() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", null, null);

        assertFalse(deleteDataset.lastConfirmed);
    }

    /**
     * A call without any anchor has no dataset of its own to protect; it is not refused, and the
     * dataset to delete still comes from the parameter, never from a default.
     */
    @Test
    void deleteWithoutAContextAnchorPassesNoCallerAnchor() {
        adapter.delete(contextWithOrigin(null), "arknet-plugin", false, null);

        assertEquals("arknet-plugin", deleteDataset.lastReference);
        assertEquals(List.of(), deleteDataset.lastCallerAnchors);
    }

    @Test
    void deleteAnswerUsesTheSingularForExactlyOneHistoryEntry() {
        deleteDataset.result = DeleteDataset.Deletion.ofRegisteredDataset(PLUGIN, Map.of(), 1L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertTrue(rendered.contains("1 history entry."), rendered);
        assertFalse(rendered.contains("1 history entries"), rendered);
    }

    @Test
    void deleteAnswerNamesTheDeletedDatasetAndWhatWentWithIt() {
        deleteDataset.result = DeleteDataset.Deletion.ofRegisteredDataset(PLUGIN,
                Map.of("arkreq:FunctionalRequirement", 3L), 12L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertTrue(rendered.contains("Deleted dataset arknet-plugin (id: p-2)"), rendered);
        assertTrue(rendered.contains("3 arkreq:FunctionalRequirement"), rendered);
        assertTrue(rendered.contains("12 history entries"), rendered);
        assertTrue(rendered.endsWith("\n\ndataset: arknet-plugin"), rendered);
    }

    @Test
    void deleteAnswerSaysSoWhenTheDatasetHeldNoModelResources() {
        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", false, null);

        assertTrue(rendered.contains("no model resources and no history entries when counted"), rendered);
    }

    @Test
    void deleteAnswerForAnUnregisteredDatasetSaysNoRegistryEntryExistedAndCarriesNoDatasetLine() {
        deleteDataset.result = DeleteDataset.Deletion.ofUnregisteredDataset(new DatasetKey("orphan"), Map.of(), 0L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "orphan", false, null);

        assertTrue(rendered.contains("Deleted the unregistered dataset orphan (no registry entry existed)"),
                rendered);
        assertFalse(rendered.contains("dataset:"), rendered);
    }

    private static final Dataset PLUGIN = new Dataset(new DatasetKey("p-2"), "arknet-plugin",
            List.of(new Anchor("/home/f/DEV/arknet-plugin", AnchorType.PATH)));

    /** Structural fake implementing {@link DeleteDataset}. */
    private static final class FakeDeleteDataset implements DeleteDataset {
        private String lastReference;
        private List<Anchor> lastCallerAnchors;
        private boolean lastConfirmed;
        private Deletion result = Deletion.ofRegisteredDataset(PLUGIN, Map.of(), 0L);

        @Override
        public Deletion delete(final String dataset, final List<Anchor> callerAnchors, final boolean confirmed) {
            lastReference = dataset;
            lastCallerAnchors = callerAnchors;
            lastConfirmed = confirmed;
            return result;
        }
    }

    /** Structural fake implementing {@link RegisterDataset}. */
    private static final class FakeRegisterDataset implements RegisterDataset {
        private String lastLabel;
        private Anchor lastAnchor;
        private String lastDescription;
        private String lastDescriptionLanguage;
        private String lastDefaultLanguage;
        private List<String> lastMaintainedLanguages;

        @Override
        public Dataset register(final String label, final Anchor anchor, final String description,
                final String descriptionLanguage, final String defaultLanguage,
                final List<String> maintainedLanguages) {
            lastLabel = label;
            lastAnchor = anchor;
            lastDescription = description;
            lastDescriptionLanguage = descriptionLanguage;
            lastDefaultLanguage = defaultLanguage;
            lastMaintainedLanguages = maintainedLanguages;
            return new Dataset(new DatasetKey("test-project"), label, List.of(anchor), description, defaultLanguage,
                    maintainedLanguages);
        }
    }

    /** Structural fake implementing {@link UpdateDataset}. */
    private static final class FakeUpdateDataset implements UpdateDataset {
        private DatasetKey lastDatasetKey;
        private String lastDescription;
        private String lastDescriptionLanguage;
        private String lastDefaultLanguage;
        private List<String> lastMaintainedLanguages;
        private Dataset result;

        @Override
        public Dataset update(final DatasetKey datasetKey, final String description,
                final String descriptionLanguage, final String defaultLanguage,
                final List<String> maintainedLanguages) {
            lastDatasetKey = datasetKey;
            lastDescription = description;
            lastDescriptionLanguage = descriptionLanguage;
            lastDefaultLanguage = defaultLanguage;
            lastMaintainedLanguages = maintainedLanguages;
            return result;
        }
    }

    /** Structural fake implementing {@link AttachAnchor}. */
    private static final class FakeAttachAnchor implements AttachAnchor {
        private DatasetKey lastDatasetKey;
        private Anchor lastAnchor;
        private Dataset result;

        @Override
        public Dataset attach(final DatasetKey datasetKey, final Anchor anchor) {
            lastDatasetKey = datasetKey;
            lastAnchor = anchor;
            return result;
        }
    }

    /** Structural fake implementing {@link RenameDataset}. */
    private static final class FakeRenameDataset implements RenameDataset {
        private DatasetKey lastDatasetKey;
        private String lastLabel;
        private Dataset result;

        @Override
        public Dataset rename(final DatasetKey datasetKey, final String newLabel) {
            lastDatasetKey = datasetKey;
            lastLabel = newLabel;
            return result;
        }
    }

    /** Structural fake implementing {@link AdoptDataset}. */
    private static final class FakeAdoptDataset implements AdoptDataset {
        private DatasetKey lastDatasetKey;
        private String lastLabel;
        private Anchor lastAnchor;

        @Override
        public Dataset adopt(final DatasetKey datasetKey, final String label, final Anchor anchor) {
            lastDatasetKey = datasetKey;
            lastLabel = label;
            lastAnchor = anchor;
            return new Dataset(datasetKey, label, List.of(anchor));
        }
    }

    /** Structural fake implementing {@link ListAdoptableDatasets}. */
    private static final class FakeListAdoptableDatasets implements ListAdoptableDatasets {
        private List<DatasetKey> all = List.of();

        @Override
        public List<DatasetKey> adoptable() {
            return all;
        }
    }

    /** Structural fake implementing {@link ListDatasets}. */
    private static final class FakeListDatasets implements ListDatasets {
        private List<Dataset> all = List.of();

        @Override
        public List<Dataset> list() {
            return all;
        }
    }

    /**
     * Fake {@link ResolveDataset}: resolves only what {@link #register} registered and, like the
     * real port, throws {@link UnknownAnchorException} rather than returning an empty result for
     * an anchor it does not know.
     */
    private static final class FakeResolveDataset implements ResolveDataset {
        private final Map<Anchor, Dataset> known = new HashMap<>();

        void register(final Anchor anchor, final Dataset dataset) {
            known.put(anchor, dataset);
        }

        @Override
        public Dataset resolve(final Anchor anchor) {
            final Dataset found = known.get(anchor);
            if (found == null) {
                throw new UnknownAnchorException(anchor);
            }
            return found;
        }
    }

    /**
     * Builds an {@link McpSyncRequestContext} carrying a fixed origin directory under
     * {@link DatasetResolver#ANCHOR_KEY} - the single thing this adapter reads out of
     * the framework context.
     *
     * <p>A dynamic proxy rather than a hand-written implementation of the interface. That
     * interface declares some thirty methods (sampling, elicitation, roots, progress, logging),
     * none of which this adapter calls; spelling them all out would produce a test file that
     * breaks whenever Spring AI adds a capability - a compile error carrying no information about
     * this adapter. The proxy stays silent on interface growth and still fails loudly, naming the
     * method, should a test ever exercise a capability beyond the transport context. The
     * framework's own builder is not an alternative here: it takes a live
     * {@code McpSyncServerExchange}, which is harder to stand up than the interface itself.</p>
     */
    private static McpSyncRequestContext contextWithOriginDir(final String originDir) {
        final McpTransportContext transport = originDir == null
                ? McpTransportContext.create(Map.of())
                : McpTransportContext.create(Map.of(DatasetResolver.ANCHOR_KEY, originDir));
        return (McpSyncRequestContext) Proxy.newProxyInstance(
                McpSyncRequestContext.class.getClassLoader(),
                new Class<?>[] {McpSyncRequestContext.class},
                (proxy, method, args) -> {
                    if ("transportContext".equals(method.getName())) {
                        return transport;
                    }
                    throw new UnsupportedOperationException(
                            "the dataset tools must not call " + method.getName());
                });
    }
}
