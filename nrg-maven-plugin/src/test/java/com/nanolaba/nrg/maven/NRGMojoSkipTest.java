package com.nanolaba.nrg.maven;

import com.nanolaba.nrg.NRG;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks {@code -Dnrg.skip=true} / {@code <skip>}: the goal says so in one line and does nothing
 * else, so a configuration that would fail the build does not get in the way either (#97).
 */
class NRGMojoSkipTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void noSystemExit() {
        NRG.exitOnFailure = false;
    }

    private Path writeSource() throws Exception {
        Path src = tempDir.resolve("README.src.md");
        Files.write(src, "Hello\n".getBytes(StandardCharsets.UTF_8));
        return src;
    }

    @Test
    void testSkipGeneratesNothingAndSaysSo() throws Exception {
        RecordingLog log = new RecordingLog();
        NRGMojo mojo = new NRGMojo();
        mojo.setLog(log);
        mojo.setFile(new String[]{writeSource().toString()});
        mojo.setSkip(true);

        mojo.execute();

        assertFalse(Files.exists(tempDir.resolve("README.md")));
        assertEquals(Collections.singletonList("info: Skipping NRG"), log.lines);
    }

    @Test
    void testTheGoalRunsWhenSkipIsFalse() throws Exception {
        RecordingLog log = new RecordingLog();
        NRGMojo mojo = new NRGMojo();
        mojo.setLog(log);
        mojo.setFile(new String[]{writeSource().toString()});
        mojo.setSkip(false);

        mojo.execute();

        assertTrue(Files.exists(tempDir.resolve("README.md")));
        assertEquals(Collections.emptyList(), log.lines);
    }

    @Test
    void testSkipComesBeforeTheTemplatesAreLookedUp() throws Exception {
        // The plugin is declared, its templates are not written yet.
        RecordingLog log = new RecordingLog();
        NRGMojo mojo = new NRGMojo();
        mojo.setLog(log);
        mojo.setFile(new String[]{tempDir.resolve("missing.src.md").toString()});
        mojo.setSkip(true);

        mojo.execute();

        assertEquals(Collections.singletonList("info: Skipping NRG"), log.lines);
    }

    @Test
    void testSkipComesBeforeTheConfigurationIsChecked() throws Exception {
        RecordingLog log = new RecordingLog();
        NRGMojo mojo = new NRGMojo();
        mojo.setLog(log);
        mojo.setFile(new String[0]);
        mojo.setWidgets(Collections.singletonList("com.example.NotBuiltYet"));
        mojo.setCheckPaths(Collections.singletonList("docs/**"));
        mojo.setSkip(true);

        mojo.execute();

        assertEquals(Collections.singletonList("info: Skipping NRG"), log.lines);
    }

    @Test
    void testThePropertyIsPrefixed() {
        // A bare "skip" would be read by every other plugin of the build that has such a property.
        String goal = NRGMojoInheritedDescriptorTest.createFilesGoal();

        assertTrue(goal.contains("<skip implementation=\"boolean\" default-value=\"false\">${nrg.skip}</skip>"), goal);
    }

    /** Keeps what the goal logs, with the level in front, instead of printing it. */
    private static final class RecordingLog extends SystemStreamLog {
        final List<String> lines = new ArrayList<>();

        @Override
        public void info(CharSequence content) {
            lines.add("info: " + content);
        }

        @Override
        public void warn(CharSequence content) {
            lines.add("warn: " + content);
        }
    }
}
