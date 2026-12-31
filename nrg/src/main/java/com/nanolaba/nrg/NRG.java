package com.nanolaba.nrg;

import com.nanolaba.logging.ConsoleLogger;
import com.nanolaba.logging.LOG;
import com.nanolaba.nrg.core.Generator;
import com.nanolaba.nrg.core.GeneratorConfig;
import com.nanolaba.nrg.core.LineEndings;
import com.nanolaba.nrg.core.NRGConstants;
import com.nanolaba.nrg.core.NRGUtil;
import com.nanolaba.nrg.core.OutputFileNameResolver;
import com.nanolaba.nrg.core.OutputFileNameValidator;
import com.nanolaba.nrg.core.PathPatternMatcher;
import com.nanolaba.nrg.core.SourceFileResolver;
import com.nanolaba.nrg.core.Validator;
import com.nanolaba.nrg.core.freeze.FreezeValidator;
import com.nanolaba.nrg.widgets.NRGWidget;
import com.nanolaba.sugar.Code;
import org.apache.commons.cli.*;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IOIntSupplier;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static com.nanolaba.nrg.core.NRGConstants.DEFAULT_CHARSET;

/**
 * CLI entry point for Nanolaba Readme Generator.
 *
 * <p>Parses command-line options ({@code -f}, {@code --charset}, {@code --version},
 * {@code --check}, {@code --validate}, etc.), wires up {@link Generator} for the requested
 * source file, and writes one output file per language declared via {@code nrg.languages}.
 * Library users can also call {@link #addWidget(NRGWidget)} before {@link #main(String...)}
 * to register custom widgets globally, or invoke {@link #run(String...)} directly to capture
 * the exit code without the {@link System#exit(int)} call.
 *
 * <p>Multiple source files may be passed positionally; {@code -f} remains a single-file alias
 * and is mutually exclusive with positional arguments. Patterns use {@code glob:} syntax
 * (see {@link com.nanolaba.nrg.core.SourceFileResolver}). With {@code --fail-fast}, the batch
 * stops at the first non-zero result; the default aggregates so every file's diagnostics
 * surface in a single run.
 */
public class NRG {

    public static final String ENV_LOG_LEVEL = "NRG_LOG_LEVEL";

    /** Exit status: everything is fine. */
    public static final int EXIT_OK = 0;
    /** Exit status of {@code --check}: a generated file differs from the template or is missing. */
    public static final int EXIT_DRIFT = 1;
    /** Exit status: a template is invalid ({@code --validate}) or generation failed. */
    public static final int EXIT_TEMPLATE_ERROR = 2;
    /** Exit status: the command line is wrong — unknown or conflicting options, no source files. */
    public static final int EXIT_USAGE = 64;

    public enum LogLevel {
        TRACE, DEBUG, INFO, WARN, ERROR;

        public static LogLevel parse(String raw) {
            if (raw == null) {
                return null;
            }
            try {
                return LogLevel.valueOf(raw.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private static List<NRGWidget> additionalWidgets = new ArrayList<>();

    public static boolean exitOnFailure = true;

    /**
     * Opens the syntax card that {@code --help syntax} prints, bundled into the jar from
     * {@code skills/nrg/SYNTAX.src.md}. A field so that tests can stand in for a build that lacks
     * the card or cannot read it.
     */
    static Supplier<InputStream> syntaxCard = () -> NRG.class.getResourceAsStream("/syntax/SYNTAX.md");

    /** nanolog's switch for its agent mode, as a system property and as an environment variable. */
    private static final String NANOLOG_AGENT_PROPERTY = "nanolog.agent";
    private static final String NANOLOG_AGENT_ENV = "NANOLOG_AGENT";

    /**
     * Turns nanolog's agent mode off for a command-line run, unless {@code nanolog.agent} /
     * {@code NANOLOG_AGENT} is set explicitly: {@code NANOLOG_AGENT=on} brings back the run log of
     * NRG, for debugging NRG itself.
     * <p>
     * Agent mode serves the code an agent works on. When an agent runs {@code nrg}, it would print a
     * {@code [NANOLOG]} notice and a run summary naming call sites inside NRG on stderr and write a
     * {@code .nanolog/} directory into the user's project: nothing a user of NRG can act on, and
     * NRG prints its own errors. Claude Code starts {@code --claude-hook} in its own environment,
     * so there nanolog always sees an agent. NRG installs its own console logger anyway, so agent
     * mode changes nothing else.
     * <p>
     * Only {@code main} does this. The Maven plugin and the tests call {@link #run(String...)} in a
     * JVM of their own and keep agent mode: the property is JVM-wide and would change it for
     * everything else there that logs through nanolog. nanolog decides on agent mode once, when
     * {@code LOG} initialises: this has to run before anything logs.
     */
    static void quietAgentMode(Function<String, String> env) {
        if (System.getProperty(NANOLOG_AGENT_PROPERTY) == null && env.apply(NANOLOG_AGENT_ENV) == null) {
            System.setProperty(NANOLOG_AGENT_PROPERTY, "off");
        }
    }

    public static void main(String... args) {
        launch(args, System::getenv, System::exit);
    }

    /**
     * Standard output for what NRG prints: UTF-8, like the files it writes, whatever the platform
     * charset. JDK 8 to 17 encode {@code System.out} in the platform charset, where every character
     * outside it, or everything non-ASCII under the POSIX locale, would come out as {@code ?}.
     *
     * <p>Wraps the {@code System.out} of the moment rather than the file descriptor, so a caller that
     * replaced it (the Maven build, the post-edit hook, a test) still receives the bytes. Every print
     * reaches {@code System.out} at once, in order with the log lines written to it directly.
     */
    static PrintStream stdout() {
        return Code.run(() -> new PrintStream(System.out, true, StandardCharsets.UTF_8.name()));
    }

    /**
     * {@link #main(String...)} with the process environment and the JVM exit passed in, so that
     * what {@code main} does around {@link #run(String...)} can be checked in-process.
     */
    static void launch(String[] args, Function<String, String> env, IntConsumer exit) {
        quietAgentMode(env);
        int code = run(args);
        if (code != 0 && exitOnFailure) {
            exit.accept(code);
        }
    }

    public static int run(String... args) {
        Thread thread = Thread.currentThread();
        ClassLoader callerClassLoader = thread.getContextClassLoader();
        try {
            return parseCommandLine(args);
        } catch (ParseException e) {
            System.err.println("Incorrect command line arguments: " + e.getMessage());
            System.err.println("To view help, run with the -h option");
            return EXIT_USAGE;
        } finally {
            // --classpath installs its own loader for the run. run() is also called in-process
            // (the Maven plugin, library users, tests), so the caller's loader is put back and
            // ours is closed instead of staying behind with its jars open.
            ClassLoader used = thread.getContextClassLoader();
            thread.setContextClassLoader(callerClassLoader);
            if (used != callerClassLoader && used instanceof URLClassLoader) {
                try {
                    ((URLClassLoader) used).close();
                } catch (IOException e) {
                    LOG.debug("Could not close the --classpath class loader: {}", e.getMessage());
                }
            }
        }
    }

    private static int parseCommandLine(String[] args) throws ParseException {
        Options options = new Options();

        Option version = new Option(null, "version", false, "print the version information and exit");
        options.addOption(version);
        Option help = new Option("h", "help", false, "print this message and exit");
        options.addOption(help);
        Option file = new Option("f", "file", true, "source file");
        file.setArgName("filename");
        file.setConverter(File::new);
        options.addOption(file);
        Option charset = new Option(null, "charset", true, "source file encoding (default: " + DEFAULT_CHARSET.displayName() + ")");
        charset.setArgName("charset");
        charset.setConverter(Charset::forName);
        options.addOption(charset);
        Option logLevel = new Option(null, "log-level", true,
                "log verbosity: trace|debug|info|warn|error (default: info, overrides $" + ENV_LOG_LEVEL + ")");
        logLevel.setArgName("level");
        options.addOption(logLevel);
        Option stdout = new Option(null, "stdout", false,
                "print generated output to stdout instead of writing files");
        options.addOption(stdout);
        Option language = new Option(null, "language", true,
                "when combined with --stdout, print only the given language variant");
        language.setArgName("code");
        options.addOption(language);
        Option variantOption = new Option(null, "variant", true,
                "when combined with --stdout, print only the given output variant (nrg.variants)");
        variantOption.setArgName("name");
        options.addOption(variantOption);
        Option widgets = new Option(null, "widgets", true,
                "comma-separated fully-qualified class names of custom NRGWidget implementations");
        widgets.setArgName("FQCN,FQCN,...");
        options.addOption(widgets);
        Option classpath = new Option(null, "classpath", true,
                "additional JARs or directories (" + File.pathSeparator + "-separated) to resolve --widgets classes");
        classpath.setArgName("path");
        options.addOption(classpath);
        Option check = new Option(null, "check", false,
                "verify generated output matches files on disk; exit 1 and print a diff when they differ");
        options.addOption(check);
        Option checkPaths = Option.builder()
                .longOpt("check-paths")
                .hasArg()
                .argName("pattern")
                .desc("limit --check to outputs matching these glob patterns " +
                        "(repeatable, cwd-relative); without it all generated outputs are checked")
                .get();
        checkPaths.setArgs(Option.UNLIMITED_VALUES);
        options.addOption(checkPaths);
        Option allowExec = new Option(null, "allow-exec", false,
                "allow the 'exec' widget to run external commands (disabled by default)");
        options.addOption(allowExec);
        Option validate = new Option(null, "validate", false,
                "validate the source template and imports without generating output; exit 2 on errors");
        options.addOption(validate);
        Option fileNamePattern = new Option(null, "file-name-pattern", true,
                "output filename pattern with placeholders <base>, <lang>, <LANG> (overrides nrg.fileNamePattern)");
        fileNamePattern.setArgName("pattern");
        options.addOption(fileNamePattern);
        Option defaultLangFileNamePattern = new Option(null, "default-language-file-name-pattern", true,
                "output filename pattern for the default language (overrides nrg.defaultLanguageFileNamePattern)");
        defaultLangFileNamePattern.setArgName("pattern");
        options.addOption(defaultLangFileNamePattern);
        Option failFast = new Option(null, "fail-fast", false,
                "stop on the first non-zero result instead of aggregating across all files");
        options.addOption(failFast);
        Option lineEnding = new Option(null, "line-ending", true,
                "output line ending: auto|lf|crlf (default: auto — preserve existing file's convention, " +
                        "fall back to platform default for new files; --check ignores LE-only differences in auto mode)");
        lineEnding.setArgName("auto|lf|crlf");
        options.addOption(lineEnding);
        Option noHeader = new Option(null, "no-header", false,
                "suppress the auto-generated head comment lines at the top of every output file");
        options.addOption(noHeader);
        Option root = new Option(null, "root", true,
                "directory the templates are confined to: imports, descriptors and output files must stay inside it " +
                        "(default: the nearest ancestor of the source file that contains .git, else the source file's directory)");
        root.setArgName("dir");
        options.addOption(root);
        Option headerText = new Option(null, "header-text", true,
                "replace the default head comment with this text (\\n, \\r, \\t, \\\\ are interpreted)");
        headerText.setArgName("text");
        options.addOption(headerText);
        Option format = new Option(null, "format", true,
                "output style: text (default), json (one JSON report on stdout, logs on stderr) " +
                        "or github (workflow annotations on stdout)");
        format.setArgName("text|json|github");
        options.addOption(format);
        Option initWrapper = new Option(null, "init-wrapper", false,
                "write nrgw, nrgw.cmd and .nrg/wrapper.properties into the current directory and exit");
        options.addOption(initWrapper);
        Option wrapperVersion = new Option(null, "wrapper-version", true,
                "with --init-wrapper: the NRG release to pin (default: this NRG's version)");
        wrapperVersion.setArgName("version");
        options.addOption(wrapperVersion);
        Option wrapperSha256 = new Option(null, "wrapper-sha256", true,
                "with --init-wrapper: sha256 of the release zip (default: the checksum published with the release)");
        wrapperSha256.setArgName("hex");
        options.addOption(wrapperSha256);
        Option manifest = new Option(null, "manifest", false,
                "print the outputs and inputs of each template (all root *.src.md files when none is given)");
        options.addOption(manifest);
        Option isGenerated = new Option(null, "is-generated", true,
                "exit 0 and print the template when the file is generated by NRG, exit 1 otherwise");
        isGenerated.setArgName("file");
        options.addOption(isGenerated);
        Option affected = Option.builder()
                .longOpt("affected")
                .hasArg()
                .argName("file")
                .desc("print the templates that read any of these files (repeatable)")
                .get();
        affected.setArgs(Option.UNLIMITED_VALUES);
        options.addOption(affected);
        Option locate = new Option(null, "locate", true,
                "print the template line that produces a line of a generated file (FILE:LINE or FILE:FIRST-LAST)");
        locate.setArgName("file:line");
        options.addOption(locate);
        Option staleTranslations = new Option(null, "stale-translations", true,
                "report places where some languages changed since the git revision and others did not; exit 1 if any");
        staleTranslations.setArgName("git-ref");
        options.addOption(staleTranslations);
        Option agentRules = new Option(null, "agent-rules", false,
                "print the instructions block for AGENTS.md / CLAUDE.md computed from the templates");
        options.addOption(agentRules);
        Option write = new Option(null, "write", true,
                "with --agent-rules: write the block into this file between its markers (with --check: verify it)");
        write.setArgName("file");
        options.addOption(write);
        Option noEnv = new Option(null, "no-env", false,
                "templates cannot read environment variables: every ${env.NAME} renders its fallback or empty");
        options.addOption(noEnv);
        Option envAllow = new Option(null, "env-allow", true,
                "templates may read only these environment variables (comma-separated; PREFIX_* matches a prefix)");
        envAllow.setArgName("NAME,PREFIX_*");
        options.addOption(envAllow);
        Option offline = new Option(null, "offline", false,
                "refuse remote imports whatever the template says (sha256-pinned URLs already in the cache still work)");
        options.addOption(offline);
        Option sandbox = new Option(null, "sandbox", false,
                "for templates you do not trust: --no-env and --offline together; cannot be combined with --allow-exec");
        options.addOption(sandbox);
        Option claudeHook = new Option(null, "claude-hook", true,
                "run as a Claude Code hook (pre-edit: refuse edits of generated files; post-edit: validate and regenerate)");
        claudeHook.setArgName("pre-edit|post-edit");
        options.addOption(claudeHook);

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);

        RunReport.Format outputFormat = RunReport.Format.parse(cmd.getOptionValue(format));
        if (outputFormat == null) {
            throw new ParseException("Invalid format: '" + cmd.getOptionValue(format) + "' (expected text|json|github)");
        }
        // Claude Code parses the whole stdout of a hook as JSON.
        applyLogLevel(resolveLogLevel(cmd.getOptionValue(logLevel)),
                outputFormat == RunReport.Format.JSON || cmd.hasOption(claudeHook));

        if (cmd.hasOption(version)) {
            printVersion();
            return 0;
        }
        if (cmd.hasOption(help)) {
            if (Arrays.asList(cmd.getArgs()).contains("syntax")) {
                return ioCommand("Cannot read the syntax card", NRG::printSyntaxCard);
            }
            printHelp(options);
            return 0;
        }
        if (cmd.hasOption(initWrapper)) {
            return ioCommand("Cannot write the wrapper files", () -> new WrapperInstaller().install(new File("."),
                    cmd.getOptionValue(wrapperVersion), cmd.getOptionValue(wrapperSha256)));
        }
        if (cmd.hasOption(wrapperVersion) || cmd.hasOption(wrapperSha256)) {
            throw new ParseException("--wrapper-version and --wrapper-sha256 require --init-wrapper");
        }

        // What the caller lets a template reach; parsed before the first mode that reads templates.
        File rootDir = cmd.hasOption(root) ? new File(cmd.getOptionValue(root)) : null;
        if (rootDir != null && !rootDir.isDirectory()) {
            throw new ParseException("--root is not a directory: " + rootDir.getAbsolutePath());
        }
        boolean sandboxFlag = cmd.hasOption(sandbox);
        if (sandboxFlag && cmd.hasOption(allowExec)) {
            throw new ParseException("--sandbox cannot be combined with --allow-exec");
        }
        GeneratorConfig.RestrictedEnvProvider envProvider =
                sandboxFlag || cmd.hasOption(noEnv) || cmd.hasOption(envAllow)
                        ? restrictedEnv(cmd.getOptionValue(envAllow)) : null;
        boolean offlineFlag = sandboxFlag || cmd.hasOption(offline);
        if (cmd.hasOption(claudeHook)) {
            Charset hookCharset = cmd.getParsedOptionValue(charset, DEFAULT_CHARSET);
            List<NRGWidget> hookWidgets = new ArrayList<>(additionalWidgets);
            return new ClaudeHook(
                    projectDir -> new ManifestCommand(hookCharset, hookWidgets, projectDir, envProvider, offlineFlag, rootDir),
                    asGiven(cmd, root, noEnv, envAllow, offline, sandbox))
                    .run(cmd.getOptionValue(claudeHook), System.in);
        }

        Charset sourceCharset = cmd.getParsedOptionValue(charset, DEFAULT_CHARSET);
        LOG.debug("Source charset: {}", sourceCharset.displayName());

        ClassLoader extraCl = buildExtraClassLoader(cmd.getOptionValue(classpath));
        if (extraCl != null) {
            Thread.currentThread().setContextClassLoader(extraCl);
        }

        // The widgets every generator of this run gets on top of the built-in ones.
        List<NRGWidget> runWidgets = new ArrayList<>(NRGUtil.loadWidgets(cmd.getOptionValue(widgets), extraCl));
        runWidgets.addAll(additionalWidgets);

        boolean toStdout = cmd.hasOption(stdout);
        boolean checkMode = cmd.hasOption(check);
        boolean validateMode = cmd.hasOption(validate);
        if (toStdout && checkMode) {
            throw new ParseException("--stdout and --check are mutually exclusive");
        }
        if (validateMode && (toStdout || checkMode)) {
            throw new ParseException("--validate is mutually exclusive with --stdout and --check");
        }
        if (toStdout && outputFormat != RunReport.Format.TEXT) {
            throw new ParseException("--format " + cmd.getOptionValue(format) + " cannot be combined with --stdout");
        }
        String[] checkPathsValues = cmd.getOptionValues(checkPaths);
        List<String> checkPathsList = checkPathsValues == null
                ? Collections.<String>emptyList()
                : Arrays.asList(checkPathsValues);
        boolean hasCheckPathsFilter = false;
        for (String p : checkPathsList) {
            if (p != null && !p.isEmpty()) {
                hasCheckPathsFilter = true;
                break;
            }
        }
        if (hasCheckPathsFilter && !checkMode) {
            throw new ParseException("--check-paths requires --check");
        }
        PathPatternMatcher checkPathFilter;
        try {
            checkPathFilter = PathPatternMatcher.compile(checkPathsList);
        } catch (IllegalArgumentException e) {
            throw new ParseException("invalid --check-paths " + e.getMessage());
        }
        String langValue = cmd.getOptionValue(language);
        if (langValue != null && !toStdout) {
            LOG.warn("--language has no effect without --stdout; ignoring");
            langValue = null;
        }
        String variantValue = cmd.getOptionValue(variantOption);
        if (variantValue != null && !toStdout) {
            LOG.warn("--variant has no effect without --stdout; ignoring");
            variantValue = null;
        }
        String fileNamePatternValue = cmd.getOptionValue(fileNamePattern);
        String defaultLangFileNamePatternValue = cmd.getOptionValue(defaultLangFileNamePattern);
        boolean noHeaderFlag = cmd.hasOption(noHeader);
        String headerTextValue = cmd.getOptionValue(headerText);
        if (noHeaderFlag && headerTextValue != null) {
            throw new ParseException("--no-header and --header-text are mutually exclusive");
        }
        LineEndings.Mode lineEndingMode;
        try {
            lineEndingMode = LineEndings.Mode.parse(cmd.getOptionValue(lineEnding));
        } catch (IllegalArgumentException e) {
            throw new ParseException(e.getMessage());
        }

        ManifestCommand query = new ManifestCommand(sourceCharset, runWidgets, new File("."),
                envProvider, offlineFlag, rootDir);
        if (cmd.hasOption(write) && !cmd.hasOption(agentRules)) {
            throw new ParseException("--write requires --agent-rules");
        }
        if (cmd.hasOption(agentRules)) {
            if (toStdout || validateMode || cmd.hasOption(manifest) || cmd.hasOption(isGenerated)
                    || cmd.hasOption(affected) || cmd.hasOption(locate) || cmd.hasOption(staleTranslations)) {
                throw new ParseException("--agent-rules cannot be combined with other modes");
            }
            if (checkMode && !cmd.hasOption(write)) {
                throw new ParseException("--agent-rules --check needs --write <file> to know which file to verify");
            }
            List<File> ruleSources = collectSourceFiles(cmd, file);
            if (ruleSources == null) {
                return EXIT_USAGE;
            }
            return ioCommand("Cannot write the agent rules", () -> query.load(ruleSources)
                    .agentRules(cmd.hasOption(write) ? new File(cmd.getOptionValue(write)) : null, checkMode));
        }

        int queryModes = (cmd.hasOption(manifest) ? 1 : 0) + (cmd.hasOption(isGenerated) ? 1 : 0)
                + (cmd.hasOption(affected) ? 1 : 0) + (cmd.hasOption(locate) ? 1 : 0)
                + (cmd.hasOption(staleTranslations) ? 1 : 0);
        if (queryModes > 1) {
            throw new ParseException("--manifest, --is-generated, --affected, --locate and --stale-translations are mutually exclusive");
        }
        if (queryModes == 1 && (toStdout || checkMode || validateMode)) {
            throw new ParseException("--manifest, --is-generated, --affected, --locate and --stale-translations cannot be "
                    + "combined with --stdout, --check or --validate");
        }

        List<File> sources = collectSourceFiles(cmd, file);
        if (sources == null) {
            return EXIT_USAGE;
        }
        if (queryModes == 1) {
            return ioCommand("Cannot list the templates", () -> {
                query.load(sources);
                if (cmd.hasOption(locate)) {
                    return query.printLocate(cmd.getOptionValue(locate), outputFormat);
                }
                if (cmd.hasOption(staleTranslations)) {
                    return query.printStaleTranslations(cmd.getOptionValue(staleTranslations), outputFormat,
                            ManifestCommand::gitShow);
                }
                if (cmd.hasOption(isGenerated)) {
                    return query.printIsGenerated(new File(cmd.getOptionValue(isGenerated)), outputFormat);
                }
                if (cmd.hasOption(affected)) {
                    List<File> changed = new ArrayList<>();
                    for (String f : cmd.getOptionValues(affected)) {
                        changed.add(new File(f));
                    }
                    return query.printAffected(changed, outputFormat);
                }
                return query.printManifest(outputFormat);
            });
        }
        if (sources.isEmpty()) {
            return EXIT_OK;
        }

        RunReport report = new RunReport(validateMode ? "validate" : checkMode ? "check" : "generate",
                new File("."));
        boolean failFastFlag = cmd.hasOption(failFast);
        int totalOutputs = 0;
        if (toStdout) {
            totalOutputs = countTotalOutputs(sources, sourceCharset, runWidgets, langValue,
                    envProvider, offlineFlag, rootDir);
        }
        int aggregateCode = EXIT_OK;
        MatchTracker checkMatchTracker = new MatchTracker();
        for (File sourceFile : sources) {
            int code;
            if (validateMode) {
                code = runValidation(sourceFile, rootDir, runWidgets, envProvider, report, outputFormat);
            } else {
                code = generate(sourceFile, sourceCharset, toStdout, langValue, runWidgets,
                        checkMode, cmd.hasOption(allowExec),
                        fileNamePatternValue, defaultLangFileNamePatternValue,
                        totalOutputs > 1, lineEndingMode,
                        noHeaderFlag, headerTextValue,
                        checkPathFilter, checkMatchTracker, rootDir, report, outputFormat,
                        envProvider, offlineFlag, variantValue);
            }
            // Codes are ordered by severity, so the batch reports the worst one.
            aggregateCode = Math.max(aggregateCode, code);
            if (code != EXIT_OK && failFastFlag) {
                break;
            }
        }
        if (checkMode && hasCheckPathsFilter && !checkMatchTracker.anyMatched()) {
            String message = "--check-paths matched no generated outputs (patterns: " + checkPathFilter.getPatterns() + ")";
            if (outputFormat == RunReport.Format.TEXT) {
                System.err.println("WARN: " + message);
            } else {
                report.addDiagnostic(new Validator.Diagnostic(null, 0, Validator.Severity.WARNING,
                        "check-paths-unmatched", message, "fix the patterns; nothing was checked"));
            }
        }
        if (outputFormat == RunReport.Format.JSON) {
            stdout().println(report.toJson(aggregateCode));
        } else if (outputFormat == RunReport.Format.GITHUB) {
            report.toGithubAnnotations().forEach(stdout()::println);
        }
        return aggregateCode;
    }

    /**
     * Combines the legacy single {@code -f} flag and the new positional source-file arguments
     * into one ordered, deduplicated list. Rejects mixing the two and rejects an overall
     * zero-match outcome. Returns {@code null} when an error has already been logged so the
     * caller can short-circuit with exit code 1; an empty list means "no -f and no positional
     * arguments — the CLI was invoked with only flags, exit cleanly".
     *
     * <p>The {@code -f} alias is treated as a literal single-file reference (no glob expansion),
     * so the historical {@code Source file does not exist:} error from {@link #generate} still
     * surfaces unchanged when a missing path is passed via {@code -f}.
     */
    private static List<File> collectSourceFiles(CommandLine cmd, Option fileOpt) throws ParseException {
        // Throws ParseException for a positional pattern that is not a valid glob.
        boolean hasFlag = cmd.hasOption(fileOpt);
        String[] positional = cmd.getArgs();
        boolean hasPositional = positional != null && positional.length > 0;
        if (hasFlag && hasPositional) {
            System.err.println("Incorrect command line arguments: -f and positional file arguments are mutually exclusive");
            System.err.println("To view help, run with the -h option");
            return null;
        }
        if (hasFlag) {
            // Preserve legacy semantics: -f points at exactly one file, no glob expansion.
            // The generate()/runValidation() helpers already emit "Source file does not exist:"
            // for missing paths, so we keep that diagnostic verbatim by skipping the resolver.
            File singleFile = (File) cmd.getParsedOptionValue(fileOpt);
            return Collections.singletonList(singleFile);
        }
        if (!hasPositional) {
            return Collections.emptyList();
        }
        List<String> patterns = new ArrayList<>();
        for (String p : positional) {
            if (p != null && !p.isEmpty()) {
                patterns.add(p);
            }
        }
        if (patterns.isEmpty()) {
            return Collections.emptyList();
        }
        SourceFileResolver.Result r;
        try {
            r = SourceFileResolver.resolve(patterns);
        } catch (IllegalArgumentException e) {
            throw new ParseException("invalid source " + e.getMessage());
        }
        // LOG.warn writes to stdout in the in-house logger; routing per-pattern empty warnings
        // straight to stderr keeps them close to the eventual "No source files matched" error
        // and matches what users expect from a warning of this kind.
        for (String p : r.getEmptyPatterns()) {
            System.err.println("WARN: No source files matched pattern: " + p);
        }
        if (r.getFiles().isEmpty()) {
            System.err.println("No source files matched any of the supplied patterns");
            return null;
        }
        return r.getFiles();
    }

    /**
     * Pre-walks every source file's {@link GeneratorConfig} once to count the total number of
     * (file, language) outputs the batch will produce. Used by {@code --stdout} to decide whether
     * per-file separator headers are needed when the batch is reduced to a single language each
     * (e.g. two single-language files = 2 outputs => headers).
     *
     * <p>{@code languageFilter}, when non-null, restricts the count to files that actually
     * declare it — matching the runtime behaviour where filtered-out files are skipped with a
     * warning. This keeps the historical "no header for single-language single-file output"
     * behaviour intact when {@code -f --language X} is used on a multi-language source.
     *
     * <p>Cheap: {@link Generator}'s constructor only reads config; full rendering is deferred to
     * {@link Generator#getResult(String)} and is performed exactly once per language.
     */
    private static int countTotalOutputs(List<File> sources, Charset charset, List<NRGWidget> widgets,
                                         String languageFilter,
                                         GeneratorConfig.RestrictedEnvProvider envProvider, boolean offline,
                                         File rootDir) {
        int total = 0;
        for (File f : sources) {
            try {
                Generator probe = confinedGenerator(f, charset, widgets, envProvider, offline, rootDir);
                List<String> declared = probe.getConfig().getLanguages();
                if (languageFilter != null) {
                    if (declared.contains(languageFilter)) {
                        total += 1;
                    }
                } else {
                    total += declared.size();
                }
            } catch (Exception e) {
                // Counting is best-effort; if the source can't even be parsed, assume 1 output.
                LOG.debug("countTotalOutputs probe failed for {}: {}", f, e.getMessage());
                total += 1;
            }
        }
        return total;
    }

    private static int runValidation(File sourceFile, File rootDir, List<NRGWidget> widgets,
                                     GeneratorConfig.RestrictedEnvProvider envProvider,
                                     RunReport report, RunReport.Format format) {
        if (!sourceFile.exists()) {
            return missingSource(sourceFile, report);
        }
        List<Validator.Diagnostic> diagnostics = new Validator(sourceFile, rootDir, widgets, envProvider).validate();
        boolean anyError = false;
        for (Validator.Diagnostic d : diagnostics) {
            if (format == RunReport.Format.TEXT) {
                System.err.println(d.toString());
            }
            if (d.isError()) anyError = true;
        }
        report.addDiagnostics(diagnostics);
        report.addFile(sourceFile, null, null, anyError ? "invalid" : "ok");
        return anyError ? EXIT_TEMPLATE_ERROR : EXIT_OK;
    }

    /** Those of {@code options} that were given, as arguments for another run of NRG. */
    private static List<String> asGiven(CommandLine cmd, Option... options) {
        List<String> args = new ArrayList<>();
        for (Option option : options) {
            if (cmd.hasOption(option)) {
                args.add("--" + option.getLongOpt());
                if (option.hasArg()) {
                    args.add(cmd.getOptionValue(option));
                }
            }
        }
        return args;
    }

    /**
     * Environment lookup for {@code --no-env} / {@code --env-allow} / {@code --sandbox}: only the
     * names in {@code allowList} (comma-separated, {@code PREFIX_*} for a prefix) are visible.
     */
    static GeneratorConfig.RestrictedEnvProvider restrictedEnv(String allowList) {
        List<String> allowed = new ArrayList<>();
        if (allowList != null) {
            for (String s : allowList.split(",")) {
                if (!s.trim().isEmpty()) {
                    allowed.add(s.trim());
                }
            }
        }
        return name -> {
            for (String pattern : allowed) {
                boolean match = pattern.endsWith("*")
                        ? name.startsWith(pattern.substring(0, pattern.length() - 1))
                        : name.equals(pattern);
                if (match) {
                    return System.getenv(name);
                }
            }
            return null;
        };
    }

    private static int missingSource(File sourceFile, RunReport report) {
        LOG.error("Source file does not exist: {}", sourceFile.getAbsolutePath());
        report.addDiagnostic(new Validator.Diagnostic(sourceFile, 0, Validator.Severity.ERROR, "source-not-found",
                "source file does not exist: " + sourceFile.getPath(), null));
        return EXIT_USAGE;
    }

    /** Records a failure that stops generation of {@code sourceFile}; text mode has already logged it. */
    private static int generationFailed(File sourceFile, RunReport report, String code, String message) {
        report.addDiagnostic(new Validator.Diagnostic(sourceFile, 0, Validator.Severity.ERROR, code, message, null));
        return EXIT_TEMPLATE_ERROR;
    }

    private static ClassLoader buildExtraClassLoader(String classpathValue) {
        if (classpathValue == null || classpathValue.isEmpty()) {
            return null;
        }
        List<URL> urls = new ArrayList<>();
        for (String entry : classpathValue.split(Pattern.quote(File.pathSeparator))) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            File f = new File(trimmed);
            if (!f.exists()) {
                LOG.warn("--classpath entry does not exist: {}", f.getAbsolutePath());
                continue;
            }
            // A file: URL always has a protocol handler, so the conversion cannot fail.
            urls.add(Code.run(() -> f.toURI().toURL()));
        }
        if (urls.isEmpty()) {
            return null;
        }
        return new URLClassLoader(urls.toArray(new URL[0]), Thread.currentThread().getContextClassLoader());
    }

    private static LogLevel resolveLogLevel(String cliValue) throws ParseException {
        String raw = cliValue;
        if (raw == null || raw.isEmpty()) {
            raw = System.getenv(ENV_LOG_LEVEL);
        }
        if (raw == null || raw.isEmpty()) {
            return LogLevel.INFO;
        }
        LogLevel parsed = LogLevel.parse(raw);
        if (parsed == null) {
            throw new ParseException("Invalid log level: '" + raw + "' (expected trace|debug|info|warn|error)");
        }
        return parsed;
    }

    public static void applyLogLevel(LogLevel level) {
        applyLogLevel(level, false);
    }

    /**
     * @param everythingToStderr send every level to stderr — {@code --format json} and
     *                           {@code --claude-hook} keep stdout for their JSON alone, while the stock logger prints below ERROR
     *                           to stdout
     */
    private static void applyLogLevel(LogLevel level, boolean everythingToStderr) {
        int threshold = level.ordinal();
        ConsoleLogger logger = new ConsoleLogger();
        if (everythingToStderr) {
            logger.setStream("err");
        }
        logger.setTraceEnabled(LogLevel.TRACE.ordinal() >= threshold);
        logger.setDebugEnabled(LogLevel.DEBUG.ordinal() >= threshold);
        logger.setInfoEnabled(LogLevel.INFO.ordinal() >= threshold);
        logger.setWarnEnabled(LogLevel.WARN.ordinal() >= threshold);
        logger.setErrorEnabled(true);
        LOG.init(logger);
    }

    private static int generate(File sourceFile, Charset charset, boolean toStdout, String languageFilter,
                                List<NRGWidget> widgets, boolean checkMode, boolean allowExec,
                                String fileNamePatternOverride, String defaultLangFileNamePatternOverride,
                                boolean perFileStdoutHeader, LineEndings.Mode lineEndingMode,
                                boolean noHeaderOverride, String headerTextOverride,
                                PathPatternMatcher checkPathFilter, MatchTracker checkMatchTracker,
                                File rootDir, RunReport report, RunReport.Format format,
                                GeneratorConfig.RestrictedEnvProvider envProvider, boolean offline,
                                String variantFilter) {
        if (!sourceFile.exists()) {
            return missingSource(sourceFile, report);
        }
        try {
            Generator first = newGenerator(sourceFile, charset, widgets, envProvider, offline, rootDir,
                    fileNamePatternOverride, defaultLangFileNamePatternOverride, noHeaderOverride, headerTextOverride);
            List<String> variants = first.getConfig().getVariants();
            if (variants.isEmpty()) {
                return processGenerator(first, sourceFile, charset, toStdout, languageFilter, checkMode, allowExec,
                        perFileStdoutHeader, lineEndingMode, checkPathFilter, checkMatchTracker, report, format);
            }
            if (variantFilter != null && !variants.contains(variantFilter)) {
                System.err.println("WARN: --variant '" + variantFilter + "' not declared in " + sourceFile.getName()
                        + " (available: " + variants + "); skipping");
                return EXIT_OK;
            }
            // Every variant is a full generation of its own; their outputs must not overlap.
            Map<File, String> claimed = new HashMap<>();
            int worst = EXIT_OK;
            Generator generator = first;
            for (String variant : variants) {
                if (variantFilter != null && !variant.equals(variantFilter)) {
                    continue;
                }
                if (generator == null) {
                    generator = newGenerator(sourceFile, charset, widgets, envProvider, offline, rootDir,
                            fileNamePatternOverride, defaultLangFileNamePatternOverride, noHeaderOverride, headerTextOverride);
                }
                generator.getConfig().setVariant(variant);
                for (String language : generator.getConfig().getLanguages()) {
                    File out = getReadmeFile(language, generator.getConfig()).getAbsoluteFile().toPath().normalize().toFile();
                    String previous = claimed.put(out, variant);
                    if (previous != null && !previous.equals(variant)) {
                        String message = "variants '" + previous + "' and '" + variant + "' write the same file " + out.getPath()
                                + "; put <variant> in nrg.fileNamePattern or set nrg.variant.<name>.file";
                        LOG.error("File name pattern error: {}", message);
                        return generationFailed(sourceFile, report, "file-name-pattern", message);
                    }
                }
                worst = Math.max(worst, processGenerator(generator, sourceFile, charset, toStdout, languageFilter,
                        checkMode, allowExec, perFileStdoutHeader || (variants.size() > 1 && variantFilter == null), lineEndingMode,
                        checkPathFilter, checkMatchTracker, report, format));
                generator = null;
            }
            return worst;
        } catch (IOException e) {
            LOG.error(e, () -> "Generation failed: " + sourceFile.getAbsolutePath());
            return generationFailed(sourceFile, report, "generation-failed", String.valueOf(e.getMessage()));
        } catch (RuntimeException e) {
            // A widget or the template itself gave up (an import outside the project root, a
            // failed remote fetch, ...). Reported as a failed generation of this file instead of
            // escaping run(), so a batch still reports the other files and its exit status.
            LOG.error(e, () -> "Generation failed: " + sourceFile.getAbsolutePath());
            return generationFailed(sourceFile, report, "generation-failed",
                    e.getMessage() != null ? e.getMessage() : e.toString());
        }
    }

    /**
     * A generator that knows what the caller allows the template to read before it reads the
     * first property value. Generation and the read-only queries both create their generators here,
     * so that {@code --root}, {@code --no-env} / {@code --env-allow} and {@code --offline} hold in
     * either; {@code --validate} renders nothing and takes the first two through {@link Validator}.
     *
     * <p>A restricted {@code envProvider} is all {@link GeneratorConfig#isEnvRestricted()} needs:
     * the config recognises its type, from construction on.
     */
    static Generator confinedGenerator(File sourceFile, Charset charset, List<NRGWidget> widgets,
                                       GeneratorConfig.RestrictedEnvProvider envProvider, boolean offline,
                                       File rootDir) throws IOException {
        Generator generator = new Generator(sourceFile, FileUtils.readFileToString(sourceFile, charset), widgets,
                envProvider, null, null, null, rootDir);
        generator.getConfig().setOffline(offline);
        return generator;
    }

    /** A generator for {@code sourceFile} with every caller-side setting applied. */
    private static Generator newGenerator(File sourceFile, Charset charset, List<NRGWidget> widgets,
                                          GeneratorConfig.RestrictedEnvProvider envProvider, boolean offline,
                                          File rootDir,
                                          String fileNamePatternOverride, String defaultLangFileNamePatternOverride,
                                          boolean noHeaderOverride, String headerTextOverride) throws IOException {
        Generator generator = confinedGenerator(sourceFile, charset, widgets, envProvider, offline, rootDir);
        GeneratorConfig config = generator.getConfig();
        if (fileNamePatternOverride != null) {
            config.getProperties().setProperty(NRGConstants.PROPERTY_FILE_NAME_PATTERN, fileNamePatternOverride);
        }
        if (defaultLangFileNamePatternOverride != null) {
            config.getProperties().setProperty(
                    NRGConstants.PROPERTY_DEFAULT_LANGUAGE_FILE_NAME_PATTERN, defaultLangFileNamePatternOverride);
        }
        if (noHeaderOverride) {
            config.getProperties().setProperty(NRGConstants.PROPERTY_NO_HEADER, "true");
        }
        if (headerTextOverride != null) {
            config.getProperties().setProperty(NRGConstants.PROPERTY_HEADER_TEXT, headerTextOverride);
        }
        return generator;
    }

    /** Checks, then generates / checks / prints one generator (one variant of a template). */
    private static int processGenerator(Generator generator, File sourceFile, Charset charset, boolean toStdout,
                                        String languageFilter, boolean checkMode, boolean allowExec,
                                        boolean perFileStdoutHeader, LineEndings.Mode lineEndingMode,
                                        PathPatternMatcher checkPathFilter, MatchTracker checkMatchTracker,
                                        RunReport report, RunReport.Format format) throws IOException {
        Optional<String> patternError = OutputFileNameValidator.findError(
                sourceFile, generator.getConfig().getDefaultLanguage(),
                generator.getConfig().getLanguages(), generator.getConfig().getProperties(),
                generator.getConfig().getProjectRoot());
        if (patternError.isPresent()) {
            LOG.error("File name pattern error: {}", patternError.get());
            return generationFailed(sourceFile, report, "file-name-pattern", patternError.get());
        }
        List<Validator.Diagnostic> freezeDiags = FreezeValidator.validate(
                sourceFile,
                FileUtils.readFileToString(sourceFile, charset),
                generator.getConfig().getLanguages());
        boolean hasFreezeError = false;
        for (Validator.Diagnostic d : freezeDiags) {
            if (d.isError()) {
                if (format == RunReport.Format.TEXT) {
                    System.err.println(d);
                }
                report.addDiagnostic(d);
                hasFreezeError = true;
            }
        }
        if (hasFreezeError) {
            return EXIT_TEMPLATE_ERROR;
        }
        generator.getConfig().setExecAllowed(allowExec);
        if (checkMode) {
            return performCheck(generator, lineEndingMode, checkPathFilter, checkMatchTracker, report, format);
        }
        if (toStdout) {
            printToStdout(generator, languageFilter, perFileStdoutHeader);
            return EXIT_OK;
        }
        return createFiles(generator, lineEndingMode, report);
    }

    private static int performCheck(Generator generator, LineEndings.Mode lineEndingMode,
                                    PathPatternMatcher filter, MatchTracker tracker,
                                    RunReport report, RunReport.Format format)
            throws IOException {
        boolean failed = false;
        File sourceFile = generator.getConfig().getSourceFile();
        for (String language : generator.getConfig().getLanguages()) {
            File readmeFile = getReadmeFile(language, generator.getConfig());
            // Force rendering for every declared language so widget/template errors continue to
            // surface in --check, even when the resulting output is excluded from the filter.
            String generatedRaw = generator.getResult(language).getContent().toString();
            if (!filter.isUnconstrained() && !filter.matches(readmeFile)) {
                continue;
            }
            tracker.record();
            if (!readmeFile.exists()) {
                System.err.println("Missing file: " + readmeFile.getName() + " (would be created by generation)");
                report.addFile(sourceFile, readmeFile, language, "missing");
                failed = true;
                continue;
            }
            // Apply the same line-ending mode to the generated content as createFiles would,
            // so AUTO mode does not flag a CRLF-vs-LF-only difference between the in-memory
            // platform-LS output and an existing file written under a different convention.
            String targetEnding = LineEndings.resolve(lineEndingMode, readmeFile, StandardCharsets.UTF_8);
            String generated = LineEndings.applyTo(generatedRaw, targetEnding);
            String existing = FileUtils.readFileToString(readmeFile, StandardCharsets.UTF_8);
            if (!generated.equals(existing)) {
                System.err.print(unifiedDiff(existing, generated, readmeFile.getName()));
                report.addFile(sourceFile, readmeFile, language, "stale");
                failed = true;
            } else {
                report.addFile(sourceFile, readmeFile, language, "ok");
            }
        }
        if (failed && format == RunReport.Format.TEXT) {
            System.err.println("Regenerate with: nrg -f " + sourceFile.getPath());
        }
        return failed ? EXIT_DRIFT : EXIT_OK;
    }

    /**
     * Renders a minimal unified-diff hunk between {@code existingContent} (on disk) and
     * {@code generatedContent} for the {@code --check} mode output. Trims common prefix
     * and suffix lines, then emits a single hunk with up to three lines of context.
     */
    static String unifiedDiff(String existingContent, String generatedContent, String filename) {
        if (Objects.equals(existingContent, generatedContent)) {
            return "";
        }
        List<String> a = splitLines(existingContent);
        List<String> b = splitLines(generatedContent);

        int prefix = 0;
        int maxPrefix = Math.min(a.size(), b.size());
        while (prefix < maxPrefix && a.get(prefix).equals(b.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        int maxSuffix = Math.min(a.size() - prefix, b.size() - prefix);
        while (suffix < maxSuffix && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) {
            suffix++;
        }

        int ctx = 3;
        int ctxStart = Math.max(0, prefix - ctx);
        int ctxEndA = Math.min(a.size(), a.size() - suffix + ctx);

        StringBuilder sb = new StringBuilder();
        String ls = System.lineSeparator();
        sb.append("--- ").append(filename).append(" (on disk)").append(ls);
        sb.append("+++ ").append(filename).append(" (generated)").append(ls);
        sb.append("@@ line ").append(prefix + 1).append(" @@").append(ls);

        for (int i = ctxStart; i < prefix; i++) {
            sb.append(' ').append(a.get(i)).append(ls);
        }
        for (int i = prefix; i < a.size() - suffix; i++) {
            sb.append('-').append(a.get(i)).append(ls);
        }
        for (int i = prefix; i < b.size() - suffix; i++) {
            sb.append('+').append(b.get(i)).append(ls);
        }
        for (int i = a.size() - suffix; i < ctxEndA; i++) {
            sb.append(' ').append(a.get(i)).append(ls);
        }
        return sb.toString();
    }

    private static List<String> splitLines(String s) {
        if (s == null || s.isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.asList(s.split("\\R", -1));
    }

    /**
     * Writes every language's output of {@code generator}. An output whose directory cannot be
     * created is reported and skipped, so the other languages are still written, but the run
     * fails with {@link #EXIT_TEMPLATE_ERROR} like any other write failure.
     */
    private static int createFiles(Generator generator, LineEndings.Mode lineEndingMode, RunReport report)
            throws IOException {
        File sourceFile = generator.getConfig().getSourceFile();
        int code = EXIT_OK;
        for (String language : generator.getConfig().getLanguages()) {
            File readmeFile = getReadmeFile(language, generator.getConfig());
            LOG.debug("Generating file for language \"{}\" - {}", language, readmeFile.getAbsolutePath());
            File parent = readmeFile.getParentFile();
            if (parent != null && !parent.exists()) {
                if (!parent.mkdirs() && !parent.isDirectory()) {
                    LOG.error("Cannot create directory for output file: {}", parent.getAbsolutePath());
                    code = generationFailed(sourceFile, report, "generation-failed",
                            "cannot create directory " + parent.getPath());
                    continue;
                }
            }
            String targetEnding = LineEndings.resolve(lineEndingMode, readmeFile, StandardCharsets.UTF_8);
            String content = LineEndings.applyTo(
                    generator.getResult(language).getContent(), targetEnding);
            boolean unchanged = readmeFile.isFile()
                    && content.equals(FileUtils.readFileToString(readmeFile, StandardCharsets.UTF_8));
            FileUtils.write(readmeFile, content, StandardCharsets.UTF_8);
            report.addFile(sourceFile, readmeFile, language, unchanged ? "unchanged" : "written");
            LOG.info("File \"{}\" created, total size {}", readmeFile.getName(), FileUtils.byteCountToDisplaySize(readmeFile.length()));
        }
        return code;
    }

    /**
     * Streams the generator's rendered output to stdout. The behavior depends on whether a
     * single-language filter is requested and whether the multi-file caller has signalled that
     * separators should be forced even for single-language files (i.e. multiple sources in one
     * batch).
     *
     * <p>When {@code languageFilter} is non-null but the file does not declare it, this is a
     * <em>skip</em> rather than an error: in a multi-file batch other files may declare it, so
     * we log a warning and move on instead of failing the whole run.
     */
    private static void printToStdout(Generator generator, String languageFilter, boolean forceHeader) {
        PrintStream out = stdout();
        List<String> languages = generator.getConfig().getLanguages();
        if (languageFilter != null) {
            if (!languages.contains(languageFilter)) {
                System.err.println("WARN: --language '" + languageFilter
                        + "' not declared in " + generator.getConfig().getSourceFile().getName()
                        + " (available: " + languages + "); skipping");
                return;
            }
            if (forceHeader) {
                File readmeFile = getReadmeFile(languageFilter, generator.getConfig());
                out.println("=== " + readmeFile.getName() + " ===");
            }
            out.print(generator.getResult(languageFilter).getContent());
            if (forceHeader) {
                out.println();
            }
            return;
        }
        boolean multiple = languages.size() > 1 || forceHeader;
        for (String lang : languages) {
            if (multiple) {
                File readmeFile = getReadmeFile(lang, generator.getConfig());
                out.println("=== " + readmeFile.getName() + " ===");
            }
            out.print(generator.getResult(lang).getContent());
            if (multiple) {
                out.println();
            }
        }
    }

    public static File getReadmeFile(String language, GeneratorConfig config) {
        return OutputFileNameResolver.resolve(
                config.getSourceFile(), config.getDefaultLanguage(), language, config.getProperties());
    }

    /**
     * Returns the output file for the given language using built-in default naming only.
     *
     * @param language        the target language code, or {@code null} for the default language.
     * @param sourceFile      the {@code *.src.md} source file.
     * @param defaultLanguage the configured default language code.
     * @return the resolved output {@link File} (e.g. {@code README.md} or {@code README.<lang>.md}).
     * @deprecated use {@link #getReadmeFile(String, GeneratorConfig)}; this overload uses
     * built-in default naming only and ignores any configured filename patterns.
     */
    @Deprecated
    public static File getReadmeFile(String language, File sourceFile, String defaultLanguage) {
        return OutputFileNameResolver.resolve(sourceFile, defaultLanguage, language, new Properties());
    }

    // Its replacement, org.apache.commons.cli.help.HelpFormatter, lays the usage out differently;
    // this one keeps the -h output that users and scripts already know.
    @SuppressWarnings("deprecation")
    private static void printHelp(Options options) {
        HelpFormatter formatter = new HelpFormatter();
        formatter.printHelp("nrg", null, options, null, true);
    }

    /**
     * {@code nrg --help syntax}: the syntax card bundled into the jar (generated from
     * {@code skills/nrg/SYNTAX.src.md}), so the reference matches the installed version and
     * needs no network.
     */
    private static int printSyntaxCard() throws IOException {
        try (InputStream in = syntaxCard.get()) {
            if (in == null) {
                System.err.println("The syntax card is missing from this build of NRG");
                return EXIT_TEMPLATE_ERROR;
            }
            stdout().print(IOUtils.toString(in, StandardCharsets.UTF_8));
            return EXIT_OK;
        }
    }

    /**
     * Runs a command that reads or writes files outside the generation pipeline (the syntax card,
     * the wrapper, the agent rules, the template queries): an I/O failure is logged with
     * {@code failure} and ends the run with {@link #EXIT_TEMPLATE_ERROR}.
     */
    private static int ioCommand(String failure, IOIntSupplier command) {
        try {
            return command.getAsInt();
        } catch (IOException e) {
            LOG.error(e, failure);
            return EXIT_TEMPLATE_ERROR;
        }
    }

    private static void printVersion() {
        stdout().println("Nanolaba Readme Generator " + getVersion());
        stdout().println("https://github.com/nanolaba/readme-generator");
    }

    public static String getVersion() {
        URL versionFile = Thread.currentThread().getContextClassLoader().getResource("version.txt");
        return versionFile == null ?
                "<unrecognized version>" :
                Code.run(() -> {
                    try (InputStream stream = versionFile.openConnection().getInputStream()) {
                        return IOUtils.toString(stream, StandardCharsets.UTF_8);
                    }
                });
    }

    public static void addWidget(NRGWidget widget) {
        Objects.requireNonNull(widget);
        additionalWidgets.add(widget);
    }

    /**
     * Counts how many outputs survived the {@code --check-paths} filter across the whole run,
     * so the multi-source loop can warn once when zero outputs matched any pattern.
     */
    private static final class MatchTracker {
        private int count;
        void record() { count++; }
        boolean anyMatched() { return count > 0; }
    }
}
