package com.nanolaba.nrg.maven;

import com.nanolaba.nrg.NRG;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks where the log level of a build comes from: {@code <logLevel>}, then {@code NRG_LOG_LEVEL},
 * then Maven's own level, that is {@code -q} and {@code -X} (#98).
 *
 * <p>The template makes NRG log at {@code DEBUG}, {@code INFO} and {@code WARN}, so the levels seen
 * on stdout tell which one was in force.
 */
class NRGMojoLogLevelTest {

    private static final String UNSET = "NRG_MOJO_TEST_UNSET";

    @TempDir
    Path tempDir;

    @BeforeEach
    void noSystemExit() {
        NRG.exitOnFailure = false;
    }

    @Test
    void testWithoutSwitchesTheLevelIsInfo() throws Exception {
        assertEquals("[INFO, WARN]", levels(MavenLevel.INFO, null, null));
    }

    @Test
    void testQuietBuildPrintsErrorsOnly() throws Exception {
        assertEquals("[]", levels(MavenLevel.ERROR, null, null));
    }

    @Test
    void testDebugBuildPrintsDebugLines() throws Exception {
        assertEquals("[DEBUG, INFO, WARN]", levels(MavenLevel.DEBUG, null, null));
    }

    @Test
    void testBuildThatShowsWarningsKeepsThem() throws Exception {
        // -Dorg.slf4j.simpleLogger.defaultLogLevel=warn: quieter than usual, but not -q.
        assertEquals("[WARN]", levels(MavenLevel.WARN, null, null));
    }

    @Test
    void testTheParameterWinsOverMavenAndTheEnvironment() throws Exception {
        assertEquals("[INFO, WARN]", levels(MavenLevel.ERROR, "info", null));
        assertEquals("[WARN]", levels(MavenLevel.DEBUG, "warn", "debug"));
    }

    @Test
    void testTheEnvironmentWinsOverMaven() throws Exception {
        assertEquals("[DEBUG, INFO, WARN]", levels(MavenLevel.ERROR, null, "debug"));
        assertEquals("[WARN]", levels(MavenLevel.DEBUG, null, "warn"));
    }

    @Test
    void testEmptyValuesCountAsNotSet() throws Exception {
        assertEquals("[]", levels(MavenLevel.ERROR, "", ""));
    }

    /** Runs the goal and returns the levels of the lines NRG logged, e.g. {@code [INFO, WARN]}. */
    private String levels(MavenLevel maven, String logLevel, String environment) throws Exception {
        Path src = tempDir.resolve("README.src.md");
        Files.write(src, ("[${env." + UNSET + "}]\n").getBytes(StandardCharsets.UTF_8));
        NRGMojo mojo = new NRGMojo();
        mojo.setLog(new LevelLog(maven));
        mojo.setFile(new String[]{src.toString()});
        mojo.setLogLevel(logLevel);
        mojo.environment = name -> NRG.ENV_LOG_LEVEL.equals(name) ? environment : null;

        PrintStream original = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8.name()));
        try {
            mojo.execute();
        } finally {
            System.setOut(original);
        }

        assertTrue(Files.exists(tempDir.resolve("README.md")));
        Set<String> levels = new TreeSet<>();
        for (String line : new String(buf.toByteArray(), StandardCharsets.UTF_8).split("\\R")) {
            String level = line.split(" ")[0];
            if (level.matches("TRACE|DEBUG|INFO|WARN|ERROR")) {
                levels.add(level);
            }
        }
        return levels.toString();
    }

    private enum MavenLevel {DEBUG, INFO, WARN, ERROR}

    /** Maven's logger at a given level: {@code -X} is {@code DEBUG}, {@code -q} is {@code ERROR}. */
    private static final class LevelLog extends SystemStreamLog {
        private final MavenLevel level;

        LevelLog(MavenLevel level) {
            this.level = level;
        }

        @Override
        public boolean isDebugEnabled() {
            return level.compareTo(MavenLevel.DEBUG) <= 0;
        }

        @Override
        public boolean isInfoEnabled() {
            return level.compareTo(MavenLevel.INFO) <= 0;
        }

        @Override
        public boolean isWarnEnabled() {
            return level.compareTo(MavenLevel.WARN) <= 0;
        }
    }
}
