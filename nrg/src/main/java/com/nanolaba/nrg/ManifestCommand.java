package com.nanolaba.nrg;

import com.nanolaba.nrg.core.GenerationResult;
import com.nanolaba.nrg.core.Generator;
import com.nanolaba.nrg.core.GeneratorConfig;
import com.nanolaba.nrg.core.LineEndings;
import com.nanolaba.nrg.core.NRGConstants;
import com.nanolaba.nrg.core.SourceOrigin;
import com.nanolaba.nrg.core.StaleTranslationFinder;
import com.nanolaba.nrg.core.TemplateManifest;
import com.nanolaba.nrg.widgets.NRGWidget;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Matcher;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/**
 * The read-only questions about a project that a hook or a coding agent asks before it edits
 * anything: {@code --manifest} (what each template writes and reads), {@code --is-generated}
 * (is this file an output, and of which template?), {@code --affected} (which templates
 * must be regenerated after these files changed?) and {@code --locate} (which template line
 * produced this line of a generated file?). The first three are answered from
 * {@link TemplateManifest}s without rendering; {@code --locate} renders the one template
 * concerned with source-map collection on. {@code --agent-rules} turns the same manifests into
 * the instruction block for an agent's {@code AGENTS.md} / {@code CLAUDE.md}.
 *
 * <p>Without explicit sources the templates are discovered: every {@code *.src.md} below the
 * working directory (skipping hidden directories, {@code node_modules}, {@code target} and
 * {@code build}) that no other discovered template imports — fragments are inputs, not roots.
 */
final class ManifestCommand {

    private static final Set<String> SKIPPED_DIRECTORIES =
            new HashSet<>(Arrays.asList("node_modules", "target", "build"));

    private final Charset charset;
    private final List<NRGWidget> widgets;
    private final File workingDirectory;
    private final GeneratorConfig.RestrictedEnvProvider envProvider;
    private final boolean offline;
    private final File projectRoot;
    private final List<TemplateManifest> manifests = new ArrayList<>();
    private boolean loadFailed;

    ManifestCommand(Charset charset, List<NRGWidget> widgets, File workingDirectory) {
        this(charset, widgets, workingDirectory, null, false, null);
    }

    /**
     * Reading a template evaluates its properties and {@code --locate} renders it, so the queries
     * take the restrictions of the caller just as generation does.
     *
     * @param workingDirectory where templates are discovered and what printed paths are relative to
     * @param envProvider      the variables a template may read; {@code null} for all of them
     * @param offline          whether remote imports are refused
     * @param projectRoot      the {@code --root} of the caller; {@code null} detects one per template
     */
    ManifestCommand(Charset charset, List<NRGWidget> widgets, File workingDirectory,
                    GeneratorConfig.RestrictedEnvProvider envProvider, boolean offline, File projectRoot) {
        this.charset = charset;
        this.widgets = widgets;
        this.workingDirectory = workingDirectory.getAbsoluteFile();
        this.envProvider = envProvider;
        this.offline = offline;
        this.projectRoot = projectRoot;
    }

    private Generator newGenerator(File source) throws IOException {
        return NRG.confinedGenerator(source, charset, widgets, envProvider, offline, projectRoot);
    }

    /** Loads the manifests of {@code sources}, or of the discovered root templates when it is empty. */
    ManifestCommand load(List<File> sources) throws IOException {
        boolean discovered = sources.isEmpty();
        for (File source : discovered ? discover() : sources) {
            if (!source.isFile()) {
                System.err.println("Source file does not exist: " + source.getPath());
                loadFailed = true;
                continue;
            }
            try {
                Generator generator = newGenerator(source);
                List<String> variants = generator.getConfig().getVariants();
                if (variants.isEmpty()) {
                    manifests.add(TemplateManifest.of(generator, charset));
                }
                for (String variant : variants) {
                    Generator forVariant = newGenerator(source);
                    forVariant.getConfig().setVariant(variant);
                    manifests.add(TemplateManifest.of(forVariant, charset));
                }
            } catch (RuntimeException e) {
                System.err.println("Cannot read " + source.getPath() + ": " + e.getMessage());
                loadFailed = true;
            }
        }
        if (discovered) {
            dropFragments();
        }
        return this;
    }

    int printManifest(RunReport.Format format) {
        if (format == RunReport.Format.JSON) {
            StringBuilder sb = new StringBuilder("{\n  \"version\": ").append(RunReport.str(NRG.getVersion().trim()))
                    .append(",\n  \"mode\": \"manifest\",\n  \"templates\": [");
            for (int i = 0; i < manifests.size(); i++) {
                TemplateManifest m = manifests.get(i);
                sb.append(i == 0 ? "\n" : ",\n").append("    {\"source\": ").append(RunReport.str(path(m.getSource())));
                if (m.getVariant() != null) {
                    sb.append(", \"variant\": ").append(RunReport.str(m.getVariant()));
                }
                List<String> outputs = new ArrayList<>();
                m.getOutputs().forEach((lang, f) -> outputs.add("{\"language\": " + RunReport.str(lang)
                        + ", \"path\": " + RunReport.str(path(f)) + "}"));
                sb.append(",\n     \"outputs\": [").append(String.join(", ", outputs));
                sb.append("],\n     \"inputs\": ").append(array(paths(m.getInputs())));
                sb.append(",\n     \"dynamic\": ").append(array(new ArrayList<>(m.getDynamic()))).append('}');
            }
            sb.append(manifests.isEmpty() ? "]\n}" : "\n  ]\n}");
            NRG.stdout().println(sb);
        } else {
            for (TemplateManifest m : manifests) {
                NRG.stdout().println(path(m.getSource()) + (m.getVariant() == null ? "" : " (variant " + m.getVariant() + ")"));
                m.getOutputs().forEach((lang, f) -> NRG.stdout().println("  output  " + path(f) + " (" + lang + ")"));
                m.getInputs().forEach(f -> NRG.stdout().println("  input   " + path(f)));
                m.getDynamic().forEach(d -> NRG.stdout().println("  dynamic " + d));
            }
        }
        return loadFailed ? NRG.EXIT_TEMPLATE_ERROR : NRG.EXIT_OK;
    }

    /** Exit status 0 and the producing template(s) when {@code file} is generated, 1 otherwise. */
    int printIsGenerated(File file, RunReport.Format format) {
        List<String> sources = new ArrayList<>();
        for (TemplateManifest m : manifests) {
            if (m.producesOutput(file)) {
                sources.add(path(m.getSource()));
            }
        }
        if (format == RunReport.Format.JSON) {
            NRG.stdout().println("{\"version\": " + RunReport.str(NRG.getVersion().trim()) + ", \"mode\": \"is-generated\", "
                    + "\"file\": " + RunReport.str(path(file)) + ", \"generated\": " + !sources.isEmpty()
                    + ", \"sources\": " + array(sources) + "}");
        } else {
            sources.forEach(NRG.stdout()::println);
        }
        return sources.isEmpty() ? 1 : NRG.EXIT_OK;
    }

    /** The templates that read any of {@code changed}, one per line. */
    int printAffected(List<File> changed, RunReport.Format format) {
        List<String> affected = new ArrayList<>();
        for (TemplateManifest m : manifests) {
            for (File f : changed) {
                if (m.readsInput(f) || readsFromDirectory(m, f)) {
                    affected.add(path(m.getSource()));
                    break;
                }
            }
        }
        if (format == RunReport.Format.JSON) {
            List<String> changedPaths = new ArrayList<>();
            changed.forEach(f -> changedPaths.add(path(f)));
            NRG.stdout().println("{\"version\": " + RunReport.str(NRG.getVersion().trim()) + ", \"mode\": \"affected\", "
                    + "\"files\": " + array(changedPaths) + ", \"affected\": " + array(affected) + "}");
        } else {
            affected.forEach(NRG.stdout()::println);
        }
        return loadFailed ? NRG.EXIT_TEMPLATE_ERROR : NRG.EXIT_OK;
    }

    /**
     * {@code --locate FILE:LINE[-END]}: renders the template that produces {@code FILE} with
     * source-map collection on and prints, for each requested line, the template line it comes
     * from and the chain of imports that led there.
     *
     * @return 0 when located, 1 when no template produces the file, 64 for a malformed or
     *         out-of-range position
     */
    int printLocate(String position, RunReport.Format format) {
        int colon = position.lastIndexOf(':');
        int first;
        int last;
        try {
            String[] bounds = position.substring(colon + 1).split("-", 2);
            first = Integer.parseInt(bounds[0]);
            last = bounds.length == 1 ? first : Integer.parseInt(bounds[1]);
        } catch (RuntimeException e) {
            System.err.println("--locate expects FILE:LINE or FILE:FIRST-LAST, got '" + position + "'");
            return NRG.EXIT_USAGE;
        }
        if (colon <= 0 || first < 1 || last < first) {
            System.err.println("--locate expects FILE:LINE or FILE:FIRST-LAST, got '" + position + "'");
            return NRG.EXIT_USAGE;
        }
        File output = new File(position.substring(0, colon));
        for (TemplateManifest m : manifests) {
            for (Map.Entry<String, File> e : m.getOutputs().entrySet()) {
                if (m.producesOutput(output) && e.getValue().equals(output.getAbsoluteFile().toPath().normalize().toFile())) {
                    return locate(m, e.getKey(), output, first, last, format);
                }
            }
        }
        System.err.println(position.substring(0, colon) + " is not generated by any of the templates");
        return 1;
    }

    private int locate(TemplateManifest m, String language, File output, int first, int last, RunReport.Format format) {
        GenerationResult result;
        try {
            Generator generator = newGenerator(m.getSource());
            generator.getConfig().setVariant(m.getVariant());
            generator.getConfig().setCollectSourceMap(true);
            result = generator.getResult(language);
        } catch (IOException | RuntimeException e) {
            System.err.println("Cannot render " + path(m.getSource()) + ": " + e.getMessage());
            return NRG.EXIT_TEMPLATE_ERROR;
        }
        String[] lines = result.getContent().toString().split("\\R", -1);
        List<SourceOrigin> map = result.getSourceMap();
        int available = Math.min(map.size(), lines.length);
        if (first > available) {
            System.err.println(path(output) + " has " + available + " lines when generated now; line " + first + " does not exist");
            return NRG.EXIT_USAGE;
        }
        int end = Math.min(last, available);
        if (format == RunReport.Format.JSON) {
            StringBuilder sb = new StringBuilder("{\"version\": ").append(RunReport.str(NRG.getVersion().trim()))
                    .append(", \"mode\": \"locate\", \"file\": ").append(RunReport.str(path(output)))
                    .append(", \"language\": ").append(RunReport.str(language))
                    .append(", \"source\": ").append(RunReport.str(path(m.getSource())))
                    .append(", \"lines\": [");
            for (int n = first; n <= end; n++) {
                sb.append(n == first ? "\n  " : ",\n  ").append("{\"line\": ").append(n)
                        .append(", \"text\": ").append(RunReport.str(lines[n - 1]))
                        .append(", \"origin\": ").append(originJson(map.get(n - 1))).append('}');
            }
            NRG.stdout().println(sb.append("\n]}"));
        } else {
            for (int n = first; n <= end; n++) {
                NRG.stdout().println(path(output) + ":" + n + ": " + describe(map.get(n - 1)));
            }
        }
        return NRG.EXIT_OK;
    }

    private String describe(SourceOrigin o) {
        if (o.getFile() == null) {
            return o.getNote() == null ? "generated" : o.getNote();
        }
        StringBuilder sb = new StringBuilder(path(o.getFile())).append(':').append(o.getLine());
        if (o.getWidget() != null) {
            sb.append(" (widget ").append(o.getWidget()).append(')');
        }
        if (o.getNote() != null) {
            sb.append(" (").append(o.getNote()).append(')');
        }
        for (SourceOrigin via = o.getImportedFrom(); via != null; via = via.getImportedFrom()) {
            sb.append(" <- imported at ").append(path(via.getFile())).append(':').append(via.getLine());
        }
        return sb.toString();
    }

    private String originJson(SourceOrigin o) {
        StringBuilder sb = new StringBuilder("{\"file\": ")
                .append(o.getFile() == null ? "null" : RunReport.str(path(o.getFile())))
                .append(", \"line\": ").append(o.getLine())
                .append(", \"widget\": ").append(o.getWidget() == null ? "null" : RunReport.str(o.getWidget()))
                .append(", \"note\": ").append(o.getNote() == null ? "null" : RunReport.str(o.getNote()))
                .append(", \"importChain\": [");
        boolean firstLink = true;
        for (SourceOrigin via = o.getImportedFrom(); via != null; via = via.getImportedFrom()) {
            sb.append(firstLink ? "" : ", ").append("{\"file\": ").append(RunReport.str(path(via.getFile())))
                    .append(", \"line\": ").append(via.getLine()).append('}');
            firstLink = false;
        }
        return sb.append("]}").toString();
    }

    /**
     * {@code --stale-translations REF}: compares every template and the template fragments it
     * imports with their version at the git revision {@code REF} and reports the places where some
     * languages changed and others did not.
     *
     * @param oldVersion reads a file as it was at {@code REF}; {@code null} when it did not exist then
     * @return 0 when nothing is reported, 1 when something is, 64 when {@code REF} cannot be read
     */
    int printStaleTranslations(String ref, RunReport.Format format, BiFunction<File, String, String> oldVersion)
            throws IOException {
        Map<File, List<String>> files = new LinkedHashMap<>();
        for (TemplateManifest m : manifests) {
            List<String> languages = new ArrayList<>(m.getOutputs().keySet());
            for (File input : m.getInputs()) {
                if (input.getName().endsWith("." + NRGConstants.DEFAULT_SOURCE_EXTENSION)) {
                    files.putIfAbsent(input, languages);
                }
            }
        }
        List<StaleTranslationFinder.Finding> findings = new ArrayList<>();
        for (Map.Entry<File, List<String>> e : files.entrySet()) {
            File file = e.getKey();
            String before = oldVersion.apply(file, ref);
            if (before == null) {
                if (roots().contains(file)) {
                    System.err.println("--stale-translations: cannot read " + path(file) + " at '" + ref
                            + "' (is it a valid revision, and was the file there? CI checkouts may need fetch-depth: 0)");
                    return NRG.EXIT_USAGE;
                }
                continue; // a fragment added since REF has nothing to be stale against
            }
            findings.addAll(StaleTranslationFinder.find(file, before, FileUtils.readFileToString(file, charset), e.getValue()));
        }
        if (format == RunReport.Format.JSON) {
            StringBuilder sb = new StringBuilder("{\"version\": ").append(RunReport.str(NRG.getVersion().trim()))
                    .append(", \"mode\": \"stale-translations\", \"base\": ").append(RunReport.str(ref))
                    .append(", \"findings\": [");
            for (int i = 0; i < findings.size(); i++) {
                StaleTranslationFinder.Finding f = findings.get(i);
                sb.append(i == 0 ? "\n  " : ",\n  ").append("{\"file\": ").append(RunReport.str(path(f.getFile())))
                        .append(", \"line\": ").append(f.getFirstLine()).append(", \"lastLine\": ").append(f.getLastLine())
                        .append(", \"kind\": ").append(RunReport.str(f.getKind()))
                        .append(", \"changed\": ").append(array(new ArrayList<>(f.getChanged())))
                        .append(", \"unchanged\": ").append(array(new ArrayList<>(f.getUnchanged())))
                        .append(", \"old\": ").append(object(f.getOldText()))
                        .append(", \"new\": ").append(object(f.getNewText())).append('}');
            }
            NRG.stdout().println(sb.append(findings.isEmpty() ? "]}" : "\n]}"));
        } else {
            for (StaleTranslationFinder.Finding f : findings) {
                String range = f.getFirstLine() == f.getLastLine() ? String.valueOf(f.getFirstLine())
                        : f.getFirstLine() + "-" + f.getLastLine();
                NRG.stdout().println(path(f.getFile()) + ":" + range + ": " + quoted(f.getChanged()) + " changed since "
                        + ref + ", " + quoted(f.getUnchanged()) + " did not"
                        + ("construct".equals(f.getKind()) ? " (in a ${...} language construct)" : ""));
                for (String language : f.getChanged()) {
                    printIndented("    " + language + " was: ", f.getOldText().get(language));
                    printIndented("    " + language + " now: ", f.getNewText().get(language));
                }
            }
            if (!findings.isEmpty()) {
                System.err.println("Update the other languages, or mark an intentional one-sided edit with "
                        + NRGConstants.TRANSLATION_OK_MARKER);
            }
        }
        return findings.isEmpty() ? NRG.EXIT_OK : NRG.EXIT_DRIFT;
    }

    private Set<File> roots() {
        Set<File> roots = new HashSet<>();
        manifests.forEach(m -> roots.add(m.getSource()));
        return roots;
    }

    private static void printIndented(String prefix, String text) {
        if (text == null || text.isEmpty()) {
            NRG.stdout().println(prefix + "(nothing)");
            return;
        }
        String[] lines = text.split("\n", -1);
        NRG.stdout().println(prefix + lines[0]);
        String pad = new String(new char[prefix.length()]).replace('\0', ' ');
        for (int i = 1; i < lines.length; i++) {
            NRG.stdout().println(pad + lines[i]);
        }
    }

    private static String quoted(Collection<String> names) {
        List<String> q = new ArrayList<>();
        names.forEach(n -> q.add("'" + n + "'"));
        return String.join(", ", q);
    }

    private static String object(Map<String, String> values) {
        List<String> entries = new ArrayList<>();
        values.forEach((key, value) -> entries.add(RunReport.str(key) + ": " + RunReport.str(value)));
        return "{" + String.join(", ", entries) + "}";
    }

    /** {@code git show REF:./NAME} run in the file's directory; {@code null} when git cannot provide it. */
    static String gitShow(File file, String ref) {
        try {
            return output(new ProcessBuilder("git", "show", ref + ":./" + file.getName())
                    .directory(file.getAbsoluteFile().getParentFile())
                    .redirectErrorStream(false)
                    .start());
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * What {@code process} prints on stdout, or {@code null} when it exits with a non-zero status.
     * Its stdin is closed at once and both output streams are drained before waiting, so a
     * child that writes more than a pipe buffer cannot block. An interrupt while waiting gives
     * {@code null} and leaves the thread's interrupt status set.
     */
    static String output(Process process) throws IOException {
        process.getOutputStream().close();
        byte[] out = IOUtils.toByteArray(process.getInputStream());
        IOUtils.toByteArray(process.getErrorStream());
        try {
            return process.waitFor() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static final String RULES_BEGIN = "<!-- nrg:agent-rules:begin -->";
    static final String RULES_END = "<!-- nrg:agent-rules:end -->";
    private static final Pattern RULES_BLOCK = Pattern.compile(
            "<!--\\s*nrg:agent-rules:begin\\s*-->.*?<!--\\s*nrg:agent-rules:end\\s*-->", Pattern.DOTALL);

    /**
     * {@code --agent-rules}: the instruction block for {@code AGENTS.md} / {@code CLAUDE.md}
     * computed from the templates — which files are generated, which to edit, the languages and
     * the commands to run. Printed, written into {@code target} between the
     * {@code nrg:agent-rules} markers (the rest of the file is kept), or, with {@code check},
     * compared with what {@code target} holds.
     *
     * @return 0, or 1 when {@code check} finds the block in {@code target} out of date
     */
    int agentRules(File target, boolean check) throws IOException {
        String block = buildAgentRules(target);
        if (target == null) {
            NRG.stdout().print(block);
            return loadFailed ? NRG.EXIT_TEMPLATE_ERROR : NRG.EXIT_OK;
        }
        String existing = target.isFile() ? FileUtils.readFileToString(target, charset) : "";
        String ending = LineEndings.resolve(LineEndings.Mode.AUTO, target, charset);
        String normalisedBlock = LineEndings.applyTo(block, ending).trim();
        Matcher m = RULES_BLOCK.matcher(existing);
        String updated;
        if (m.find()) {
            updated = existing.substring(0, m.start()) + normalisedBlock + existing.substring(m.end());
        } else if (existing.trim().isEmpty()) {
            updated = normalisedBlock + ending;
        } else {
            updated = existing + (existing.endsWith("\n") ? "" : ending) + ending + normalisedBlock + ending;
        }
        if (check) {
            if (updated.equals(existing)) {
                return NRG.EXIT_OK;
            }
            System.err.print(NRG.unifiedDiff(existing, updated, target.getName()));
            System.err.println("Update with: nrg --agent-rules --write " + target.getPath());
            return NRG.EXIT_DRIFT;
        }
        if (!updated.equals(existing)) {
            FileUtils.write(target, updated, charset);
            NRG.stdout().println("Updated the NRG block in " + target.getPath());
        } else {
            NRG.stdout().println("The NRG block in " + target.getPath() + " is up to date");
        }
        return loadFailed ? NRG.EXIT_TEMPLATE_ERROR : NRG.EXIT_OK;
    }

    private String buildAgentRules(File target) {
        String nl = "\n";
        String command = new File(workingDirectory, "nrgw").isFile()
                && new File(workingDirectory, WrapperInstaller.PROPERTIES_PATH).isFile() ? "./nrgw" : "nrg";
        StringBuilder sb = new StringBuilder();
        sb.append(RULES_BEGIN).append(nl);
        sb.append("## Generated documentation (NRG)").append(nl).append(nl);
        sb.append("_This block is generated by `nrg --agent-rules").append(target == null ? "" : " --write " + path(target))
                .append("`; do not edit it by hand._").append(nl).append(nl);
        if (manifests.isEmpty()) {
            sb.append("- No NRG templates (`*.src.md`) were found.").append(nl);
            return sb.append(RULES_END).append(nl).toString();
        }

        List<String> generated = new ArrayList<>();
        Set<String> languages = new LinkedHashSet<>();
        Set<File> templateFragments = new TreeSet<>();
        Set<File> embedded = new TreeSet<>();
        Set<File> roots = new HashSet<>();
        boolean dateDependent = false;
        for (TemplateManifest m : manifests) {
            roots.add(m.getSource());
        }
        for (TemplateManifest m : manifests) {
            List<String> outputs = new ArrayList<>();
            m.getOutputs().forEach((lang, f) -> outputs.add("`" + path(f) + "`"));
            generated.add(String.join(", ", outputs) + " (from `" + path(m.getSource()) + "`)");
            languages.addAll(m.getOutputs().keySet());
            for (File input : m.getInputs()) {
                if (roots.contains(input)) {
                    continue;
                }
                if (input.getName().endsWith("." + NRGConstants.DEFAULT_SOURCE_EXTENSION)) {
                    templateFragments.add(input);
                } else {
                    embedded.add(input);
                }
            }
            dateDependent |= m.getDynamic().contains("date");
        }
        Set<String> templates = new LinkedHashSet<>();
        manifests.forEach(m -> templates.add("`" + path(m.getSource()) + "`"));

        sb.append("- Generated by NRG, never edit by hand: ").append(String.join("; ", generated)).append('.').append(nl);
        sb.append("- Edit the templates instead: ").append(String.join(", ", templates));
        if (!templateFragments.isEmpty()) {
            Set<String> patterns = new TreeSet<>();
            templateFragments.forEach(f -> patterns.add("`" + path(f.getParentFile()) + "/*." + NRGConstants.DEFAULT_SOURCE_EXTENSION + "`"));
            sb.append(", and the fragments they import (").append(String.join(", ", patterns)).append(')');
        }
        sb.append('.').append(nl);
        if (!embedded.isEmpty()) {
            List<String> files = new ArrayList<>();
            embedded.forEach(f -> files.add("`" + path(f) + (f.isDirectory() ? "/" : "") + "`"));
            sb.append("- These files are embedded in the generated documentation; regenerate after changing, renaming or moving them: ")
                    .append(String.join(", ", files)).append('.').append(nl);
        }
        if (languages.size() > 1) {
            List<String> quoted = new ArrayList<>();
            languages.forEach(l -> quoted.add("`" + l + "`"));
            List<String> rest = new ArrayList<>(languages);
            String firstLang = rest.remove(0);
            sb.append("- Languages: ").append(String.join(", ", quoted)).append(". A line tagged `<!--").append(firstLang)
                    .append("-->` has a counterpart for ");
            List<String> others = new ArrayList<>();
            rest.forEach(l -> others.add("`<!--" + l + "-->`"));
            sb.append(String.join(", ", others)).append(" next to it; update all of them, and give every `${")
                    .append(firstLang).append(":'...'}` construct an entry for each language.").append(nl);
        }
        String sources = String.join(" ", templatesAsArguments());
        sb.append("- After a change: `").append(command).append(" --validate ").append(sources).append(" && ")
                .append(command).append(' ').append(sources).append("`. Commit the templates together with the regenerated files.")
                .append(nl);
        if (dateDependent) {
            sb.append("- The output contains the generation date, so `--check` reports a difference whenever the date changes;")
                    .append(" CI should gate on `--validate`.").append(nl);
        }
        return sb.append(RULES_END).append(nl).toString();
    }

    private List<String> templatesAsArguments() {
        Set<String> args = new LinkedHashSet<>();
        for (TemplateManifest m : manifests) {
            String p = path(m.getSource());
            args.add(p.contains(" ") ? "\"" + p + "\"" : p);
        }
        return new ArrayList<>(args);
    }

    /** A changed file inside a directory that {@code fileTree} lists changes that listing. */
    private static boolean readsFromDirectory(TemplateManifest m, File changed) {
        Path path = changed.getAbsoluteFile().toPath().normalize();
        for (File input : m.getInputs()) {
            if (input.isDirectory() && path.startsWith(input.toPath())) {
                return true;
            }
        }
        return false;
    }

    private List<File> discover() throws IOException {
        Path root = workingDirectory.toPath().normalize();
        TemplateFinder finder = new TemplateFinder(root);
        Files.walkFileTree(root, finder);
        List<File> found = finder.getFound();
        Collections.sort(found);
        return found;
    }

    /**
     * Collects the {@code *.src.md} files of a directory tree for template discovery, in the
     * order the file system lists them.
     *
     * <p>Hidden directories and {@link #SKIPPED_DIRECTORIES} are not entered unless they are the
     * root of the walk itself, and an entry that cannot be read is passed over: one unreadable
     * directory must not hide every template of the project.
     */
    static final class TemplateFinder extends SimpleFileVisitor<Path> {

        private final Path root;
        private final List<File> found = new ArrayList<>();

        TemplateFinder(Path root) {
            this.root = root;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
            boolean skip = !dir.equals(root) && (name.startsWith(".") || SKIPPED_DIRECTORIES.contains(name));
            return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            if (file.getFileName().toString().endsWith("." + NRGConstants.DEFAULT_SOURCE_EXTENSION)) {
                found.add(file.toFile());
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) {
            return FileVisitResult.CONTINUE;
        }

        List<File> getFound() {
            return found;
        }
    }

    private void dropFragments() {
        Set<File> imported = new HashSet<>();
        for (TemplateManifest m : manifests) {
            for (File input : m.getInputs()) {
                if (!input.equals(m.getSource())) {
                    imported.add(input);
                }
            }
        }
        manifests.removeIf(m -> imported.contains(m.getSource()));
    }

    private List<String> paths(Collection<File> files) {
        List<String> result = new ArrayList<>();
        files.forEach(f -> result.add(path(f)));
        return result;
    }

    List<TemplateManifest> getManifests() {
        return Collections.unmodifiableList(manifests);
    }

    /** {@code file} relative to the working directory, with {@code /} separators (absolute when outside it). */
    String path(File file) {
        Path absolute = file.getAbsoluteFile().toPath().normalize();
        Path base = workingDirectory.toPath().normalize();
        String result = absolute.startsWith(base) ? base.relativize(absolute).toString() : absolute.toString();
        return result.replace(File.separatorChar, '/');
    }

    private static String array(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(RunReport.str(values.get(i)));
        }
        return sb.append(']').toString();
    }
}
