package com.nanolaba.nrg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code --no-env}, {@code --env-allow}, {@code --offline} and {@code --sandbox}: switches the
 * caller sets for templates it does not trust, which no template property can lift.
 */
public class SandboxCliTest extends DefaultNRGTest {

    @TempDir
    Path tempDir;

    /** Any variable that is set in the test JVM, so that "not visible" is distinguishable from "unset". */
    private static String someSetVariable() {
        return someSetVariable("[^}]+");
    }

    /** The same, with a value that can be a part of a file name. */
    private static String someSetVariableForAFileName() {
        return someSetVariable("[A-Za-z0-9_.-]+");
    }

    private static String someSetVariable(String valueRegex) {
        for (Map.Entry<String, String> e : System.getenv().entrySet()) {
            if (e.getKey().matches("[A-Za-z_][A-Za-z0-9_]*") && e.getValue().matches(valueRegex)) {
                return e.getKey();
            }
        }
        throw new IllegalStateException("no environment variable to test with");
    }

    private String render(String body, String... flags) throws IOException {
        Path src = tempDir.resolve("README.src.md");
        Files.write(src, body.getBytes(StandardCharsets.UTF_8));
        String[] args = new String[flags.length + 4];
        System.arraycopy(flags, 0, args, 0, flags.length);
        args[flags.length] = "--stdout";
        args[flags.length + 1] = "--no-header";
        args[flags.length + 2] = "-f";
        args[flags.length + 3] = src.toString();
        NRG.run(args);
        return getOutAndClear();
    }

    @Test
    public void testNoEnvHidesEveryVariableAndKeepsFallbacks() throws IOException {
        String name = someSetVariable();
        String body = "<!--@copied=${env." + name + "}-->\n[${env." + name + "}] [${copied}] [${env." + name + ":fallback}]\n";

        assertFalse(render(body).contains("[] [] [fallback]"), "visible without restrictions");
        String restricted = render(body, "--no-env", "--log-level", "warn");
        assertTrue(restricted.contains("[] [] [fallback]"), "hidden in lines and in property values: " + restricted);
        assertTrue(restricted.contains("not available under --no-env"), "the warning says why: " + restricted);
    }

    @Test
    public void testNoEnvCoversPropertiesOfAnImportedFile() throws IOException {
        String name = someSetVariable();
        Files.write(tempDir.resolve("part.src.md"),
                ("<!--@copied=${env." + name + ":hidden}-->\n[${copied}]\n").getBytes(StandardCharsets.UTF_8));
        String body = "${widget:import(path='part.src.md')}\n";

        assertFalse(render(body).contains("[hidden]"), "visible without restrictions");
        assertTrue(render(body, "--no-env").contains("[hidden]"));
    }

    @Test
    public void testNoEnvCoversPropertiesInTheTableOfContentsPass() throws IOException {
        String name = someSetVariable();
        String body = "<!--@copied=${env." + name + ":hidden}-->\n${widget:toc}\n## Value ${copied}\n";

        assertFalse(render(body).contains("- [Value hidden]"), "visible without restrictions");
        assertTrue(render(body, "--no-env").contains("- [Value hidden]"));
    }

    @Test
    public void testEnvAllowListsNamesAndPrefixes() throws IOException {
        String name = someSetVariable();
        String value = System.getenv(name);
        String body = "[${env." + name + "}]\n";

        assertTrue(render(body, "--env-allow", name).contains("[" + value + "]"));
        assertTrue(render(body, "--env-allow", name.substring(0, 1) + "*").contains("[" + value + "]"));
        assertTrue(render(body, "--env-allow", "SOMETHING_ELSE").contains("[]"));
    }

    @Test
    public void testRestrictedEnvMatching() {
        Function<String, String> env = NRG.restrictedEnv(" CI , GITHUB_* ");
        String name = someSetVariable();
        assertNull(NRG.restrictedEnv(null).apply(name));
        assertNull(env.apply("CIX"));
        assertEquals(System.getenv("CI"), env.apply("CI"));
    }

    @Test
    public void testSandboxRefusesRemoteImportsEvenWhenTheTemplateAllowsThem() throws IOException {
        Path src = tempDir.resolve("README.src.md");
        Files.write(src, ("<!--@nrg.allowRemoteImports=true-->\n"
                + "${widget:import(url='https://example.com/x.md', run-generator='false')}\n").getBytes(StandardCharsets.UTF_8));

        assertEquals(NRG.EXIT_TEMPLATE_ERROR, NRG.run("--sandbox", "--format", "json", "-f", src.toString()));
        assertTrue(getOutAndClear().contains("disabled by --offline / --sandbox"));
    }

    /** Writes the template next to its output {@code README.md}, whose path is returned for {@code --locate}. */
    private String template(String body) throws IOException {
        Files.write(tempDir.resolve("README.src.md"), body.getBytes(StandardCharsets.UTF_8));
        return tempDir.resolve("README.md").toString();
    }

    @Test
    public void testNoEnvCoversValidate() throws IOException {
        String name = someSetVariableForAFileName();
        template("<!--@part=${env." + name + ":hidden}-->\n${widget:import(path='x-${part}.md')}\n");
        String src = tempDir.resolve("README.src.md").toString();

        assertEquals(NRG.EXIT_TEMPLATE_ERROR, NRG.run("--validate", "-f", src));
        assertTrue(getErrAndClear().contains("'x-" + System.getenv(name) + ".md'"), "visible without restrictions");
        assertEquals(NRG.EXIT_TEMPLATE_ERROR, NRG.run("--validate", "--no-env", "-f", src));
        String restricted = getErrAndClear();
        assertTrue(restricted.contains("import path not found: 'x-hidden.md'"), restricted);
    }

    @Test
    public void testNoEnvCoversTheReadOnlyQueries() throws IOException {
        String name = someSetVariableForAFileName();
        String output = template("<!--@nrg.defaultLanguageFileNamePattern=README.md-->\n<!--@nrg.languages=en,ru-->\n"
                + "<!--@nrg.fileNamePattern=${env." + name + ":hidden}.<lang>.md-->\n"
                + "[${env." + name + ":hidden}]\n");
        String src = tempDir.resolve("README.src.md").toString();

        // Only the JSON form of --locate prints the rendered text of the line.
        assertEquals(NRG.EXIT_OK, NRG.run("--locate", output + ":1-9", "--format", "json", "-f", src));
        assertTrue(getOutAndClear().contains("[" + System.getenv(name) + "]"), "visible without restrictions");
        assertEquals(NRG.EXIT_OK, NRG.run("--locate", output + ":1-9", "--format", "json", "--no-env", "-f", src));
        String located = getOutAndClear();
        assertTrue(located.contains("[hidden]"), located);

        assertEquals(NRG.EXIT_OK, NRG.run("--manifest", "--no-env", "-f", src));
        String manifest = getOutAndClear();
        assertTrue(manifest.contains("hidden.ru.md"), manifest);
        assertEquals(NRG.EXIT_OK, NRG.run("--agent-rules", "--no-env", "-f", src));
        String rules = getOutAndClear();
        assertTrue(rules.contains("hidden.ru.md"), rules);
    }

    @Test
    public void testOfflineCoversLocate() throws IOException {
        // Port 1 of this machine: were the switch ignored, the attempt would fail at once and stay local.
        String output = template("<!--@nrg.allowRemoteImports=true-->\n"
                + "${widget:import(url='http://127.0.0.1:1/x.md', run-generator='false')}\n");
        String src = tempDir.resolve("README.src.md").toString();

        for (String flag : new String[]{"--offline", "--sandbox"}) {
            assertEquals(NRG.EXIT_TEMPLATE_ERROR, NRG.run("--locate", output + ":1", flag, "-f", src));
            String err = getErrAndClear();
            assertTrue(err.contains("remote imports are disabled by --offline / --sandbox"), flag + ": " + err);
        }
    }

    @Test
    public void testSandboxRejectsAllowExec() {
        assertEquals(NRG.EXIT_USAGE, NRG.run("--sandbox", "--allow-exec", "-f", "README.src.md"));
        assertTrue(getErrAndClear().contains("--sandbox cannot be combined with --allow-exec"));
    }
}
