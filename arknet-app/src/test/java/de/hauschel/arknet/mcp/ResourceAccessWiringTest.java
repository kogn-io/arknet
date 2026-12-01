// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.provider.tool.SyncMcpToolProvider;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.resource.adapter.mcp.ResourceAccessMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.ResourceListMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.ResourceReadMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.TextSearchMcpTools;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.port.in.ChangeExample;
import de.hauschel.arknet.resource.application.port.in.FindText;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.ReadResources;
import de.hauschel.arknet.resource.application.port.in.ResourceHistory;
import de.hauschel.arknet.req.application.RequirementService;
import de.hauschel.arknet.pr.shared.RequirementCode;
import de.hauschel.arknet.req.domain.Requirement;
import de.hauschel.arknet.ul.application.TermService;
import de.hauschel.arknet.dm.shared.TermCode;
import de.hauschel.arknet.ul.domain.Term;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.analysis.adapter.mcp.AdrCheckMcpTools;
import de.hauschel.arknet.mcpsupport.ProjectResolver;

/**
 * The composition root's wiring of the tool surface: {@code describe} and {@code submit} are the
 * only write path, {@code resource_get}, {@code resource_history}, {@code resource_list} and
 * {@code text_search} the read path, and no model component offers a tool of its own type. A
 * document taken from {@code describe} runs through {@code submit} and is read back through
 * {@code resource_get} and through the core of its component, which the store report still reads.
 *
 * <p>Which tools a context offers is asked the way the Spring AI annotation scanner asks it: every
 * bean with an {@link McpTool} method goes through {@link SyncMcpToolProvider}. The full MCP
 * server auto-configuration and its transport stay out of scope, as in
 * {@link ArknetMcpConfigurationTest}.</p>
 */
class ResourceAccessWiringTest {

    private static final String LANGUAGE = "en";

    private static final String EXAMPLE_HEADING = "Example document (creates one resource; runs as it stands):\n";

    private static final String THEN = "\nThen ";

    private static final String PREFIXES_HEADING = "\nPrefixes behind every name above:";

    private static final String EXAMPLE_TEXT = "Example text";

    private static final String CHANGED_TEXT = "Changed example text";

    /** The whole tool surface of a daemon: nothing beside it, nothing missing. */
    private static final List<String> TOOL_SURFACE = List.of(
            "describe", "submit",
            "resource_get", "resource_history", "resource_list", "text_search",
            "store_check", "trace_matrix", "impact_analysis", "orphan_check", "role_usecase_matrix",
            "term_cooccurrence", "adr_check",
            "store_overview", "project_export",
            "project_add", "project_adopt", "project_attach_anchor", "project_delete", "project_list",
            "project_rename", "project_update");

    @TempDir
    Path storageDir;

    /** Where the registered project's anchor lives - apart from {@link #storageDir}, which the store lists. */
    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void offersDescribeSubmitTheGenericReadToolsAndNoTypeSpecificTool() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ResourceAccessMcpTools.class);
                    assertThat(context).hasSingleBean(ResourceReadMcpTools.class);
                    assertThat(context).hasSingleBean(ResourceListMcpTools.class);
                    assertThat(context).hasSingleBean(TextSearchMcpTools.class);
                    assertThat(context).hasSingleBean(AdrCheckMcpTools.class);
                    assertThat(toolNames(context))
                            .as("each tool is offered by exactly one bean, and no type-specific tool is left")
                            .containsExactlyInAnyOrderElementsOf(TOOL_SURFACE);
                });
    }

    /**
     * One read service serves all four read ports, so the resource schema it is built over is built
     * once per daemon start: a second bean for any port would build it a second time.
     */
    @Test
    void theFourReadPortsAreOneObjectAndSoShareOneSchema() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ReadService.class);
                    ReadService service = context.getBean(ReadService.class);
                    assertThat(context.getBean(ReadResources.class)).isSameAs(service);
                    assertThat(context.getBean(ResourceHistory.class)).isSameAs(service);
                    assertThat(context.getBean(ListResources.class)).isSameAs(service);
                    assertThat(context.getBean(FindText.class)).isSameAs(service);
                });
    }

    @Test
    void aTermFromTheDescribedExampleIsReadBackAndUpdatedThroughTheGenericAndTheCoreReadPath() {
        onEnabledStore((context, tools, anchor) -> {
            // given
            String type = "skos:Concept";
            String description = tools.describe(null, type, null, anchor);
            // the shapes require skos:definition, so the example carries the one the typed read path needs
            String document = example(description);

            // when
            String created = tools.submit(null, document, anchor, null);

            // then
            String code = code(created, "TERM");
            ResourceReadMcpTools reader = context.getBean(ResourceReadMcpTools.class);
            assertThat(reader.resourceGet(null, code, null, null, anchor)).contains(code, EXAMPLE_TEXT);
            assertThat(coreTerm(context, anchor, code)).isEqualTo(EXAMPLE_TEXT);

            // when
            tools.submit(null, changeExample(description, "Update").replace(ChangeExample.PLACEHOLDER,
                    "<" + code + ">"), anchor, null);

            // then
            assertThat(reader.resourceGet(null, code, null, null, anchor)).contains(code, CHANGED_TEXT);
            assertThat(coreTerm(context, anchor, code)).isEqualTo(CHANGED_TEXT);
        });
    }

    @Test
    void aRequirementFromTheDescribedExampleIsReadBackThroughTheGenericAndTheCoreReadPath() {
        onEnabledStore((context, tools, anchor) -> {
            // given
            String type = "arkreq:FunctionalRequirement";
            String document = example(tools.describe(null, type, null, anchor));

            // when
            String created = tools.submit(null, document, anchor, null);

            // then
            String code = code(created, "FR");
            assertThat(context.getBean(RequirementService.class)
                    .get(project(context, anchor), new RequirementCode(code), null)
                    .map(Requirement::title))
                    .hasValue(EXAMPLE_TEXT);
            assertThat(context.getBean(ResourceReadMcpTools.class).resourceGet(null, code, null, null, anchor))
                    .contains("# " + code + " [", EXAMPLE_TEXT);
        });
    }

    private void onEnabledStore(final EnabledStoreBody body) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Path checkout = Files.createDirectories(workspace.resolve("resource-access"));
                    context.getBean(ProjectService.class).register("resource-access",
                            new Anchor(checkout.toString(), AnchorType.PATH), null, null, LANGUAGE, null);
                    body.accept(context, context.getBean(ResourceAccessMcpTools.class), checkout.toString());
                });
    }

    private static String coreTerm(final AssertableApplicationContext context, final String anchor,
            final String code) {
        return context.getBean(TermService.class).get(project(context, anchor), new TermCode(code), null)
                .map(Term::definition)
                .orElseThrow();
    }

    private static ProjectId project(final AssertableApplicationContext context, final String anchor) {
        return context.getBean(ProjectResolver.class).resolve(anchor).id();
    }

    /** The tool names the Spring AI annotation scanner would publish for the beans of this context. */
    private static List<String> toolNames(final AssertableApplicationContext context) {
        List<Object> toolBeans = new ArrayList<>();
        context.getBeansOfType(Object.class).values().stream()
                .filter(bean -> Arrays.stream(bean.getClass().getMethods())
                        .anyMatch(method -> method.isAnnotationPresent(McpTool.class)))
                .forEach(toolBeans::add);
        return new SyncMcpToolProvider(toolBeans).getToolSpecifications().stream()
                .map(specification -> specification.tool().name())
                .toList();
    }

    private static String example(final String description) {
        int start = description.indexOf(EXAMPLE_HEADING);
        assertThat(start).as("describe shows an example document:\n%s", description).isNotNegative();
        String rest = description.substring(start + EXAMPLE_HEADING.length());
        int then = rest.indexOf(THEN);
        return rest.substring(0, then >= 0 ? then : rest.indexOf(PREFIXES_HEADING));
    }

    private static String changeExample(final String description, final String activity) {
        String rest = description.substring(description.indexOf(EXAMPLE_HEADING));
        for (String block : rest.split(Pattern.quote(THEN))) {
            if (block.contains("a arkres:" + activity)) {
                String document = block.substring(block.indexOf(":\n") + 2);
                int prefixes = document.indexOf(PREFIXES_HEADING);
                return prefixes >= 0 ? document.substring(0, prefixes) : document;
            }
        }
        throw new AssertionError("describe shows no " + activity + " example:\n" + description);
    }

    private static String code(final String submitted, final String prefix) {
        Matcher matcher = Pattern.compile("\\b" + prefix + "-\\d+\\b").matcher(submitted);
        assertThat(matcher.find()).as("submit names a %s code:\n%s", prefix, submitted).isTrue();
        return matcher.group();
    }

    @FunctionalInterface
    private interface EnabledStoreBody {
        void accept(AssertableApplicationContext context, ResourceAccessMcpTools tools, String anchor)
                throws Exception;
    }
}
