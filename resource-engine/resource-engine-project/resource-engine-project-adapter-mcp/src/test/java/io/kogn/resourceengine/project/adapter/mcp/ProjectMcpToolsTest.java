// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.mcp;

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

import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.project.application.port.in.AdoptProject;
import io.kogn.resourceengine.project.application.port.in.AttachAnchor;
import io.kogn.resourceengine.project.application.port.in.DeleteProject;
import io.kogn.resourceengine.project.application.port.in.ListAdoptableDatasets;
import io.kogn.resourceengine.project.application.port.in.ListProjects;
import io.kogn.resourceengine.project.application.port.in.RegisterProject;
import io.kogn.resourceengine.project.application.port.in.RenameProject;
import io.kogn.resourceengine.project.application.port.in.ResolveProject;
import io.kogn.resourceengine.project.application.port.in.UpdateProject;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.project.domain.Project;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.project.domain.UnknownAnchorException;
import io.kogn.resourceengine.mcpsupport.FieldLanguageLookup;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;

/**
 * Scaffold-level check that the adapter declares exactly the seven project tools, resolves the
 * caller's own project from its transport-context anchor rather than from any derived {@link
 * ProjectResolver} workspace, and never turns an unknown-anchor situation into a silent default.
 */
class ProjectMcpToolsTest {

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
            public Map<String, Set<String>> ofResource(ProjectId projectId, String code) {
                return byField;
            }

            @Override
            public Map<String, Set<String>> ofProjectRegistration(String projectLabel) {
                return byField;
            }
        });
    }

    private final FakeRegisterProject registerProject = new FakeRegisterProject();
    private final FakeAttachAnchor attachAnchor = new FakeAttachAnchor();
    private final FakeRenameProject renameProject = new FakeRenameProject();
    private final FakeUpdateProject updateProject = new FakeUpdateProject();
    private final FakeDeleteProject deleteProject = new FakeDeleteProject();
    private final FakeListProjects listProjects = new FakeListProjects();
    private final FakeAdoptProject adoptProject = new FakeAdoptProject();
    private final FakeListAdoptableDatasets listAdoptable = new FakeListAdoptableDatasets();
    private final FakeResolveProject resolveProject = new FakeResolveProject();
    private final ProjectMcpTools adapter = new ProjectMcpTools(registerProject, adoptProject,
            attachAnchor, renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject, NO_TRANSLATIONS);

    @Test
    void declaresTheSevenProjectTools() {
        final List<String> names = Arrays.stream(adapter.getClass().getDeclaredMethods())
                .map(m -> m.getAnnotation(McpTool.class))
                .filter(a -> a != null)
                .map(McpTool::name)
                .toList();

        assertEquals(7, names.size());
        assertTrue(names.containsAll(List.of("project_add", "project_adopt", "project_attach_anchor",
                "project_rename", "project_update", "project_delete", "project_list")));
    }

    @Test
    void rejectsNullInPort() {
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                null, adoptProject, attachAnchor, renameProject, updateProject, deleteProject, listProjects, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, null, attachAnchor, renameProject, updateProject, deleteProject, listProjects, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, null, renameProject, updateProject, deleteProject, listProjects, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, null, updateProject, deleteProject, listProjects, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, renameProject, null, deleteProject, listProjects, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, renameProject, updateProject, null, listProjects,
                listAdoptable, resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, renameProject, updateProject, deleteProject, null, listAdoptable,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, renameProject, updateProject, deleteProject, listProjects, null,
                resolveProject, NO_TRANSLATIONS));
        assertThrows(NullPointerException.class, () -> new ProjectMcpTools(
                registerProject, adoptProject, attachAnchor, renameProject, updateProject, deleteProject, listProjects,
                listAdoptable, null, NO_TRANSLATIONS));
    }

    @Test
    void adoptPassesTheDatasetIdLabelAndContextAnchorThrough() {
        final String rendered =
                adapter.adopt(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "arknet", null, null);

        assertEquals(new ProjectId("arknet"), adoptProject.lastDatasetId);
        assertEquals("arknet", adoptProject.lastLabel);
        assertEquals(new Anchor("/home/f/DEV/arknet", AnchorType.PATH), adoptProject.lastAnchor);
        assertTrue(rendered.contains("arknet"), rendered);
    }

    /**
     * Adoption without any anchor must fail, and the message must point at {@code project_adopt}'s
     * own parameter - sending such a caller to {@code project_add} would have it create a second,
     * empty project beside the very data it is trying to reach.
     */
    @Test
    void adoptWithoutAnyAnchorFailsAndPointsAtItsOwnParameter() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.adopt(contextWithOrigin(null), "arknet", "arknet", null, null));

        assertTrue(ex.getMessage().contains("project_adopt"), ex.getMessage());
        assertTrue(ex.getMessage().contains("'anchor'"), ex.getMessage());
    }

    /**
     * The adoptable datasets are rendered by {@code project_list} itself: a caller asking what
     * exists should not have to know that "registered" and "present in the store" can differ
     * before it can find out that they do.
     */
    @Test
    void listRendersUnregisteredDatasetsAlongsideTheRegisteredProjects() {
        listProjects.all = List.of(new Project(new ProjectId("p-1"), "registered",
                List.of(new Anchor("/home/f/registered", AnchorType.PATH))));
        listAdoptable.all = List.of(new ProjectId("arknet"), new ProjectId("second-project"));

        final String rendered = adapter.list();

        assertTrue(rendered.contains("registered"), rendered);
        assertTrue(rendered.contains("Unregistered datasets"), rendered);
        assertTrue(rendered.contains("arknet"), rendered);
        assertTrue(rendered.contains("second-project"), rendered);
    }

    /** Nothing left to adopt means no section at all, so the listing stays quiet once migrated. */
    @Test
    void listOmitsTheUnregisteredSectionWhenThereIsNothingToAdopt() {
        listProjects.all = List.of(new Project(new ProjectId("p-1"), "registered",
                List.of(new Anchor("/home/f/registered", AnchorType.PATH))));

        assertTrue(!adapter.list().contains("Unregistered datasets"), adapter.list());
    }

    @Test
    void addPassesLabelAndTheContextAnchorAsPathThrough() {
        final String rendered =
                adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null, null, null, null, null);

        assertEquals("arknet", registerProject.lastLabel);
        assertEquals(new Anchor("/home/f/DEV/arknet", AnchorType.PATH), registerProject.lastAnchor);
        assertTrue(rendered.contains("arknet"), rendered);
    }

    @Test
    void addWithAnExplicitAnchorParameterUsesItInsteadOfTheContextAnchor() {
        adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "https://example.org/arknet", "url",
                null, null, null, null);

        assertEquals(new Anchor("https://example.org/arknet", AnchorType.URL), registerProject.lastAnchor);
    }

    @Test
    void addWithoutAContextAnchorAndWithoutAnExplicitAnchorParameterFailsInsteadOfDefaulting() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.add(null, "arknet", null, null, null, null, null, null));

        assertTrue(ex.getMessage().contains("project_add"), ex.getMessage());
    }

    /** {@code project_add}'s new description/language/defaultLanguage arguments pass straight through. */
    @Test
    void addPassesDescriptionLanguageAndDefaultLanguageThrough() {
        adapter.add(contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null,
                "Ein Beispielprojekt.", "de", "de", List.of("de", "en"));

        assertEquals("Ein Beispielprojekt.", registerProject.lastDescription);
        assertEquals("de", registerProject.lastDescriptionLanguage);
        assertEquals("de", registerProject.lastDefaultLanguage);
        assertEquals(List.of("de", "en"), registerProject.lastMaintainedLanguages,
                "the maintained set travels through the same tool call, not through a second one");
    }

    @Test
    void attachAnchorResolvesTheTargetProjectFromTheContextAnchorAndAttachesTheNewOne() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);
        attachAnchor.result = new Project(target.id(), target.label(),
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));

        final String rendered = adapter.attachAnchor(
                contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path", null);

        assertEquals(target.id(), attachAnchor.lastProjectId);
        assertEquals(new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH), attachAnchor.lastAnchor);
        assertTrue(rendered.contains("arknet-wt"), rendered);
    }

    @Test
    void attachAnchorWithAnExplicitCallerAnchorResolvesTheCallerWithoutATransportContext() {
        final Anchor callerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);
        attachAnchor.result = new Project(target.id(), target.label(),
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));

        final String rendered = adapter.attachAnchor(
                null, "/home/f/DEV/arknet-wt", "path", "https://example.org/arknet");

        assertEquals(target.id(), attachAnchor.lastProjectId);
        assertEquals(new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH), attachAnchor.lastAnchor);
        assertTrue(rendered.contains("arknet-wt"), rendered);
    }

    @Test
    void attachAnchorWithBothAContextAnchorAndAnExplicitCallerAnchorPrefersTheExplicitOne() {
        final Anchor contextAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Anchor explicitCallerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Project fromContext = new Project(new ProjectId("wrong"), "wrong", List.of(contextAnchor));
        final Project fromExplicit = new Project(new ProjectId("p-1"), "arknet", List.of(explicitCallerAnchor));
        resolveProject.register(contextAnchor, fromContext);
        resolveProject.register(explicitCallerAnchor, fromExplicit);
        attachAnchor.result = fromExplicit;

        adapter.attachAnchor(contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path",
                "https://example.org/arknet");

        assertEquals(fromExplicit.id(), attachAnchor.lastProjectId);
    }

    @Test
    void attachAnchorWithoutAContextAnchorAndWithoutAnExplicitCallerAnchorFailsInsteadOfDefaulting() {
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.attachAnchor(null, "/home/f/DEV/arknet-wt", "path", null));

        assertTrue(ex.getMessage().contains("callerAnchor"), ex.getMessage());
        assertFalse(ex.getMessage().contains("project_add"), ex.getMessage());
    }

    @Test
    void renameOnlyChangesTheLabelOfTheProjectResolvedFromTheContextAnchor() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);
        renameProject.result = new Project(target.id(), "arknet-renamed", target.anchors());

        final String rendered = adapter.rename(contextWithOrigin("/home/f/DEV/arknet"), "arknet-renamed", null);

        assertEquals(target.id(), renameProject.lastProjectId);
        assertEquals("arknet-renamed", renameProject.lastLabel);
        assertTrue(rendered.contains("arknet-renamed"), rendered);
    }

    @Test
    void renameWithAnExplicitCallerAnchorResolvesTheCallerWithoutATransportContext() {
        final Anchor callerAnchor = new Anchor("https://example.org/arknet", AnchorType.URL);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);
        renameProject.result = new Project(target.id(), "arknet-renamed", target.anchors());

        final String rendered =
                adapter.rename(null, "arknet-renamed", "https://example.org/arknet");

        assertEquals(target.id(), renameProject.lastProjectId);
        assertEquals("arknet-renamed", renameProject.lastLabel);
        assertTrue(rendered.contains("arknet-renamed"), rendered);
    }

    @Test
    void updateOnlyChangesDescriptionAndDefaultLanguageOfTheProjectResolvedFromTheContextAnchor() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);
        updateProject.result = new Project(target.id(), target.label(), target.anchors(),
                "Ein Beispielprojekt.", "de");

        final String rendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), "Ein Beispielprojekt.", "de", "de",
                List.of("de", "en"), null);

        assertEquals(target.id(), updateProject.lastProjectId);
        assertEquals("Ein Beispielprojekt.", updateProject.lastDescription);
        assertEquals("de", updateProject.lastDescriptionLanguage);
        assertEquals("de", updateProject.lastDefaultLanguage);
        assertEquals(List.of("de", "en"), updateProject.lastMaintainedLanguages);
        assertTrue(rendered.contains("Ein Beispielprojekt."), rendered);
    }

    // --- Answer shapes: project line, list-field diff (kogn-io/arknet#597/#598) ---------------

    /**
     * Every writing tool closes its answer with the project it actually hit - here for each of
     * the five writing tools, rendered from the very {@link Project} the in-port returned rather
     * than from any session anchor (kogn-io/arknet#597).
     */
    @Test
    void everyWritingToolClosesItsAnswerWithTheProject() {
        final String addRendered = adapter.add(
                contextWithOrigin("/home/f/DEV/arknet"), "arknet", null, null, null, null, null, null);
        assertTrue(addRendered.endsWith("\n\nproject: arknet"), addRendered);

        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor));
        resolveProject.register(callerAnchor, target);

        attachAnchor.result = new Project(target.id(), "arknet",
                List.of(callerAnchor, new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH)));
        final String attachRendered = adapter.attachAnchor(
                contextWithOrigin("/home/f/DEV/arknet"), "/home/f/DEV/arknet-wt", "path", null);
        assertTrue(attachRendered.endsWith("\n\nproject: arknet"), attachRendered);

        renameProject.result = new Project(target.id(), "arknet-renamed", target.anchors());
        final String renameRendered =
                adapter.rename(contextWithOrigin("/home/f/DEV/arknet"), "arknet-renamed", null);
        assertTrue(renameRendered.endsWith("\n\nproject: arknet-renamed"), renameRendered);

        updateProject.result = new Project(target.id(), "arknet", target.anchors(), "Ein Beispielprojekt.", "de");
        final String updateRendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), "Ein Beispielprojekt.", "de", "de", null, null);
        assertTrue(updateRendered.endsWith("\n\nproject: arknet"), updateRendered);

        final String adoptRendered =
                adapter.adopt(contextWithOrigin("/home/f/DEV/arknet"), "arknet", "arknet", null, null);
        assertTrue(adoptRendered.endsWith("\n\nproject: arknet"), adoptRendered);
    }

    /** A read tool carries no project line - the signal is about writes (kogn-io/arknet#597). */
    @Test
    void listCarriesNoProjectLine() {
        listProjects.all = List.of(new Project(new ProjectId("p-1"), "arknet",
                List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH))));

        assertTrue(!adapter.list().contains("project:"), adapter.list());
    }

    /**
     * {@code languages} replaces the maintained set wholesale, so a caller restating it from
     * memory silently drops what it forgot. The diff is computed from the field before and after
     * the write (kogn-io/arknet#598).
     */
    @Test
    void updateNamesWhatLeftAndWhatJoinedTheMaintainedLanguages() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                null, "de", List.of("de", "en"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = new Project(target.id(), target.label(), target.anchors(), null, "de",
                List.of("de", "fr"));

        final String rendered = adapter.update(
                contextWithOrigin("/home/f/DEV/arknet"), null, null, null, List.of("de", "fr"), null);

        assertTrue(rendered.startsWith("maintainedLanguage: removed en, added fr\n"), rendered);
    }

    /** A {@code project_update} that leaves the maintained set alone costs no diff line. */
    @Test
    void updateStaysSilentWhenTheMaintainedLanguagesDidNotChange() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                null, "de", List.of("de", "en"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = target;

        final String rendered =
                adapter.update(contextWithOrigin("/home/f/DEV/arknet"), null, null, "de", null, null);

        assertTrue(!rendered.contains("maintainedLanguage:"), rendered);
    }

    @Test
    void listRendersEveryProjectWithAllItsAnchorsAndItsOpaqueId() {
        listProjects.all = List.of(
                new Project(new ProjectId("id-1"), "arknet",
                        List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH),
                                new Anchor("/home/f/DEV/arknet-wt", AnchorType.PATH))),
                new Project(new ProjectId("id-2"), "sample-project",
                        List.of(new Anchor("/home/f/DEV/sample-project", AnchorType.PATH))));

        final String rendered = adapter.list();

        assertTrue(rendered.contains(
                "arknet [/home/f/DEV/arknet (path), /home/f/DEV/arknet-wt (path)] (id: id-1)"), rendered);
        assertTrue(rendered.contains("sample-project [/home/f/DEV/sample-project (path)] (id: id-2)"), rendered);
    }

    @Test
    void listRendersEachAnchorSoItIsCopyablePlainAsTheProjectAnchorParameter() {
        // Regression for issue #386: the type must not be a prefix on the copyable value, or
        // pasting the rendered anchor straight into a tool's 'projectAnchor' parameter (which
        // expects Anchor#value alone) fails.
        final Anchor uuidAnchor = new Anchor("da82fde6-0104-4de2-95d7-4f40f3d0660f", AnchorType.UUID);
        listProjects.all = List.of(new Project(new ProjectId("id-1"), "arknet-adr-dryrun-2", List.of(uuidAnchor)));

        final String rendered = adapter.list();

        assertTrue(rendered.contains("[" + uuidAnchor.value() + " (uuid)]"), rendered);
    }

    @Test
    void listOfNoProjectsRendersAPlaceholder() {
        assertEquals("(no projects)", adapter.list());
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
    void unknownAnchorExceptionFromResolveProjectIsPropagatedNotSwallowedIntoAReturnString() {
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
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = target;
        final ProjectMcpTools bilingual = new ProjectMcpTools(registerProject, adoptProject, attachAnchor,
                renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject,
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
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = new Project(target.id(), target.label(), target.anchors(),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        final ProjectMcpTools bilingual = new ProjectMcpTools(registerProject, adoptProject, attachAnchor,
                renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject,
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
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = target;
        final ProjectMcpTools bilingual = new ProjectMcpTools(registerProject, adoptProject, attachAnchor,
                renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject,
                new StaleTranslationHint(lookupBeforeTheWrite(Map.of("description", Set.of("de")))));

        final String rendered = bilingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "An example project.", "en", null, null, null);

        assertFalse(rendered.contains("stale"), rendered);
    }

    /** A project maintaining a single language has no other language to warn about. */
    @Test
    void updateStaysSilentForASingleLanguageProject() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = target;
        final ProjectMcpTools monolingual = new ProjectMcpTools(registerProject, adoptProject, attachAnchor,
                renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject,
                hints(Map.of("description", Set.of("de", "en"))));

        final String rendered = monolingual.update(contextWithOrigin("/home/f/DEV/arknet"),
                "Ein Beispielprojekt.", "de", null, null, null);

        assertFalse(rendered.contains("stale"), rendered);
    }

    /**
     * An omitted {@code language} writes an untagged description here rather than falling back to
     * the project's default the way every model-writing tool does - such a call names no language
     * and so gets no signal.
     */
    @Test
    void updateStaysSilentForAnUntaggedDescription() {
        final Anchor callerAnchor = new Anchor("/home/f/DEV/arknet", AnchorType.PATH);
        final Project target = new Project(new ProjectId("p-1"), "arknet", List.of(callerAnchor),
                "Ein Beispielprojekt.", "de", List.of("de", "en"));
        resolveProject.register(callerAnchor, target);
        updateProject.result = target;
        final ProjectMcpTools bilingual = new ProjectMcpTools(registerProject, adoptProject, attachAnchor,
                renameProject, updateProject, deleteProject, listProjects, listAdoptable, resolveProject,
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
            public Map<String, Set<String>> ofResource(final ProjectId projectId, final String code) {
                assertNull(updateProject.lastProjectId, "the lookup must run before the write");
                return byField;
            }

            @Override
            public Map<String, Set<String>> ofProjectRegistration(final String projectLabel) {
                assertNull(updateProject.lastProjectId, "the lookup must run before the write");
                return byField;
            }
        };
    }

    @Test
    void deleteNamesTheProjectExplicitlyAndPassesTheCallersOwnAnchorOnlyForTheGuard() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertEquals("arknet-plugin", deleteProject.lastReference);
        assertEquals(List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH)), deleteProject.lastCallerAnchors);
        assertTrue(deleteProject.lastConfirmed);
    }

    /**
     * Both anchors a call can carry name a project the session may be working in - the header and
     * the {@code projectAnchor} override - so both reach the own-project guard (reviews of
     * kogn-io/arknet#712).
     */
    @Test
    void deleteGuardsBothTheHeaderAndTheProjectAnchorOverride() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true,
                "/home/f/DEV/elsewhere");

        assertEquals(List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH),
                new Anchor("/home/f/DEV/elsewhere", AnchorType.PATH)), deleteProject.lastCallerAnchors);
    }

    @Test
    void deleteWithOnlyAProjectAnchorOverrideStillGuardsIt() {
        adapter.delete(contextWithOrigin(null), "arknet-plugin", true, "/home/f/DEV/arknet-plugin");

        assertEquals(List.of(new Anchor("/home/f/DEV/arknet-plugin", AnchorType.PATH)),
                deleteProject.lastCallerAnchors);
    }

    /** An omitted confirmation is no confirmation. */
    @Test
    void deleteWithoutConfirmIsUnconfirmed() {
        adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", null, null);

        assertFalse(deleteProject.lastConfirmed);
    }

    /**
     * A call without any anchor has no project of its own to protect; it is not refused, and the
     * project to delete still comes from the parameter, never from a default.
     */
    @Test
    void deleteWithoutAContextAnchorPassesNoCallerAnchor() {
        adapter.delete(contextWithOrigin(null), "arknet-plugin", false, null);

        assertEquals("arknet-plugin", deleteProject.lastReference);
        assertEquals(List.of(), deleteProject.lastCallerAnchors);
    }

    @Test
    void deleteAnswerUsesTheSingularForExactlyOneHistoryEntry() {
        deleteProject.result = DeleteProject.Deletion.ofProject(PLUGIN, Map.of(), 1L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertTrue(rendered.contains("1 history entry."), rendered);
        assertFalse(rendered.contains("1 history entries"), rendered);
    }

    @Test
    void deleteAnswerNamesTheDeletedProjectAndWhatWentWithIt() {
        deleteProject.result = DeleteProject.Deletion.ofProject(PLUGIN,
                Map.of("arkreq:FunctionalRequirement", 3L), 12L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", true, null);

        assertTrue(rendered.contains("Deleted project arknet-plugin (id: p-2)"), rendered);
        assertTrue(rendered.contains("3 arkreq:FunctionalRequirement"), rendered);
        assertTrue(rendered.contains("12 history entries"), rendered);
        assertTrue(rendered.endsWith("\n\nproject: arknet-plugin"), rendered);
    }

    @Test
    void deleteAnswerSaysSoWhenTheProjectHeldNoModelResources() {
        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "arknet-plugin", false, null);

        assertTrue(rendered.contains("no model resources and no history entries when counted"), rendered);
    }

    @Test
    void deleteAnswerForAnUnregisteredDatasetSaysNoRegistryEntryExistedAndCarriesNoProjectLine() {
        deleteProject.result = DeleteProject.Deletion.ofUnregisteredDataset(new ProjectId("orphan"), Map.of(), 0L);

        final String rendered = adapter.delete(contextWithOrigin("/home/f/DEV/arknet"), "orphan", false, null);

        assertTrue(rendered.contains("Deleted the unregistered dataset orphan (no registry entry existed)"),
                rendered);
        assertFalse(rendered.contains("project:"), rendered);
    }

    private static final Project PLUGIN = new Project(new ProjectId("p-2"), "arknet-plugin",
            List.of(new Anchor("/home/f/DEV/arknet-plugin", AnchorType.PATH)));

    /** Structural fake implementing {@link DeleteProject}. */
    private static final class FakeDeleteProject implements DeleteProject {
        private String lastReference;
        private List<Anchor> lastCallerAnchors;
        private boolean lastConfirmed;
        private Deletion result = Deletion.ofProject(PLUGIN, Map.of(), 0L);

        @Override
        public Deletion delete(final String project, final List<Anchor> callerAnchors, final boolean confirmed) {
            lastReference = project;
            lastCallerAnchors = callerAnchors;
            lastConfirmed = confirmed;
            return result;
        }
    }

    /** Structural fake implementing {@link RegisterProject}. */
    private static final class FakeRegisterProject implements RegisterProject {
        private String lastLabel;
        private Anchor lastAnchor;
        private String lastDescription;
        private String lastDescriptionLanguage;
        private String lastDefaultLanguage;
        private List<String> lastMaintainedLanguages;

        @Override
        public Project register(final String label, final Anchor anchor, final String description,
                final String descriptionLanguage, final String defaultLanguage,
                final List<String> maintainedLanguages) {
            lastLabel = label;
            lastAnchor = anchor;
            lastDescription = description;
            lastDescriptionLanguage = descriptionLanguage;
            lastDefaultLanguage = defaultLanguage;
            lastMaintainedLanguages = maintainedLanguages;
            return new Project(new ProjectId("test-project"), label, List.of(anchor), description, defaultLanguage,
                    maintainedLanguages);
        }
    }

    /** Structural fake implementing {@link UpdateProject}. */
    private static final class FakeUpdateProject implements UpdateProject {
        private ProjectId lastProjectId;
        private String lastDescription;
        private String lastDescriptionLanguage;
        private String lastDefaultLanguage;
        private List<String> lastMaintainedLanguages;
        private Project result;

        @Override
        public Project update(final ProjectId projectId, final String description,
                final String descriptionLanguage, final String defaultLanguage,
                final List<String> maintainedLanguages) {
            lastProjectId = projectId;
            lastDescription = description;
            lastDescriptionLanguage = descriptionLanguage;
            lastDefaultLanguage = defaultLanguage;
            lastMaintainedLanguages = maintainedLanguages;
            return result;
        }
    }

    /** Structural fake implementing {@link AttachAnchor}. */
    private static final class FakeAttachAnchor implements AttachAnchor {
        private ProjectId lastProjectId;
        private Anchor lastAnchor;
        private Project result;

        @Override
        public Project attach(final ProjectId projectId, final Anchor anchor) {
            lastProjectId = projectId;
            lastAnchor = anchor;
            return result;
        }
    }

    /** Structural fake implementing {@link RenameProject}. */
    private static final class FakeRenameProject implements RenameProject {
        private ProjectId lastProjectId;
        private String lastLabel;
        private Project result;

        @Override
        public Project rename(final ProjectId projectId, final String newLabel) {
            lastProjectId = projectId;
            lastLabel = newLabel;
            return result;
        }
    }

    /** Structural fake implementing {@link AdoptProject}. */
    private static final class FakeAdoptProject implements AdoptProject {
        private ProjectId lastDatasetId;
        private String lastLabel;
        private Anchor lastAnchor;

        @Override
        public Project adopt(final ProjectId datasetId, final String label, final Anchor anchor) {
            lastDatasetId = datasetId;
            lastLabel = label;
            lastAnchor = anchor;
            return new Project(datasetId, label, List.of(anchor));
        }
    }

    /** Structural fake implementing {@link ListAdoptableDatasets}. */
    private static final class FakeListAdoptableDatasets implements ListAdoptableDatasets {
        private List<ProjectId> all = List.of();

        @Override
        public List<ProjectId> adoptable() {
            return all;
        }
    }

    /** Structural fake implementing {@link ListProjects}. */
    private static final class FakeListProjects implements ListProjects {
        private List<Project> all = List.of();

        @Override
        public List<Project> list() {
            return all;
        }
    }

    /**
     * Fake {@link ResolveProject}: resolves only what {@link #register} registered and, like the
     * real port, throws {@link UnknownAnchorException} rather than returning an empty result for
     * an anchor it does not know.
     */
    private static final class FakeResolveProject implements ResolveProject {
        private final Map<Anchor, Project> known = new HashMap<>();

        void register(final Anchor anchor, final Project project) {
            known.put(anchor, project);
        }

        @Override
        public Project resolve(final Anchor anchor) {
            final Project found = known.get(anchor);
            if (found == null) {
                throw new UnknownAnchorException(anchor);
            }
            return found;
        }
    }

    /**
     * Builds an {@link McpSyncRequestContext} carrying a fixed origin directory under
     * {@link ProjectResolver#ANCHOR_KEY} - the single thing this adapter reads out of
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
                : McpTransportContext.create(Map.of(ProjectResolver.ANCHOR_KEY, originDir));
        return (McpSyncRequestContext) Proxy.newProxyInstance(
                McpSyncRequestContext.class.getClassLoader(),
                new Class<?>[] {McpSyncRequestContext.class},
                (proxy, method, args) -> {
                    if ("transportContext".equals(method.getName())) {
                        return transport;
                    }
                    throw new UnsupportedOperationException(
                            "the project tools must not call " + method.getName());
                });
    }
}
