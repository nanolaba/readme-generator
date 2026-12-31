package com.nanolaba.nrg.core;

import com.nanolaba.logging.LOG;
import com.nanolaba.nrg.core.freeze.DiskFreezeIndex;
import com.nanolaba.nrg.widgets.*;
import com.nanolaba.sugar.Code;
import org.apache.commons.lang3.StringUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.StringReader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.nanolaba.nrg.core.NRGConstants.*;

/**
 * Holds the parsed configuration for one source template: declared languages,
 * properties, widgets, and lazily-resolved external descriptors (POM, npm, Gradle).
 *
 * <p>Construction parses the source body in two passes:
 * <ol>
 *   <li>First pass extracts the bootstrap properties {@code nrg.languages} and
 *       {@code nrg.defaultLanguage} so subsequent rendering knows which language variants exist.</li>
 *   <li>Second pass collects every other {@code <!--@key=value-->} marker into {@link #properties}.</li>
 * </ol>
 *
 * <p>Default widgets are always registered; {@code nrg.widgets} (if defined) and any
 * caller-supplied widgets are added on top. {@link #rootGenerator} distinguishes the
 * top-level generator from sub-generators created by {@code ImportWidget} — only the root
 * strips NRG metadata and unescapes characters during the final pass.
 */
public class GeneratorConfig {

    private final List<NRGWidget> widgets = new ArrayList<>();
    private final List<NRGWidget> callerWidgets = new ArrayList<>();
    private final List<NRGWidget> inheritableWidgets = new ArrayList<>();

    private final File sourceFile;
    private final String sourceFileBody;
    /** The template as given, before ignore blocks are stripped; kept for {@link #getSourceLineNumbers()}. */
    private final String templateText;
    private List<Integer> sourceLineNumbers;
    private boolean collectSourceMap = false;
    private boolean envRestricted = false;
    private boolean offline = false;
    private List<List<SourceOrigin>> pendingWidgetOrigins;
    private final Properties properties = new Properties();

    private File rootSourceFile;
    private File projectRoot;
    private List<String> importChain;
    private List<String> languages = Collections.singletonList("en");
    private List<String> variants = Collections.emptyList();
    private String defaultLanguage;
    private String widgetsProperty;
    private boolean rootGenerator = true;
    private boolean execAllowed = false;
    private boolean structureScan = false;
    private Function<String, String> envProvider = System::getenv;
    private final Set<String> warnedMissingEnvVars = new HashSet<>();
    private PomReader pomReader;
    private boolean pomReaderInitialised = false;
    private final Set<String> warnedMissingPomPaths = new HashSet<>();

    private NpmReader npmReader;
    private boolean npmReaderInitialised = false;
    private final Set<String> warnedMissingNpmPaths = new HashSet<>();

    private GradleReader gradleReader;
    private boolean gradleReaderInitialised = false;
    private final Set<String> warnedMissingGradlePaths = new HashSet<>();

    private final Map<File, DiskFreezeIndex> diskFreezeIndexCache = new HashMap<>();
    private final Set<String> warnedMissingFreezeIds = new HashSet<>();


    public GeneratorConfig(File sourceFile, String templateText, List<NRGWidget> widgets) {
        this(sourceFile, templateText, widgets, null, null, null, null);
    }

    public GeneratorConfig(File sourceFile, String templateText, List<NRGWidget> widgets,
                           Function<String, String> envProvider) {
        this(sourceFile, templateText, widgets, envProvider, null, null, null);
    }

    public GeneratorConfig(File sourceFile, String templateText, List<NRGWidget> widgets,
                           Function<String, String> envProvider, PomReader pomReader) {
        this(sourceFile, templateText, widgets, envProvider, pomReader, null, null);
    }

    public GeneratorConfig(File sourceFile, String templateText, List<NRGWidget> widgets,
                           Function<String, String> envProvider, PomReader pomReader,
                           NpmReader npmReader, GradleReader gradleReader) {
        this(sourceFile, templateText, widgets, envProvider, pomReader, npmReader, gradleReader, null);
    }

    /**
     * The constructor to use when the caller restricts the template. Property values are
     * rendered while the config is being built, so an environment or a project root set
     * afterwards comes too late for {@code <!--@key=${env.NAME}-->} and
     * {@code <!--@key=${pom.version}-->}.
     *
     * @param envProvider lookup behind {@code ${env.NAME}}; {@code null} reads the environment of the process
     * @param projectRoot directory the template is confined to; {@code null} detects it (see {@link ProjectRoot})
     */
    public GeneratorConfig(File sourceFile, String templateText, List<NRGWidget> widgets,
                           Function<String, String> envProvider, PomReader pomReader,
                           NpmReader npmReader, GradleReader gradleReader, File projectRoot) {
        this.sourceFile = sourceFile;
        this.projectRoot = projectRoot;
        this.templateText = templateText;
        this.sourceFileBody = IgnoreBlockStripper.strip(templateText);
        this.rootSourceFile = sourceFile;
        if (envProvider != null) {
            this.envProvider = envProvider;
        }
        if (pomReader != null) {
            this.pomReader = pomReader;
            this.pomReaderInitialised = true;
        }
        if (npmReader != null) {
            this.npmReader = npmReader;
            this.npmReaderInitialised = true;
        }
        if (gradleReader != null) {
            this.gradleReader = gradleReader;
            this.gradleReaderInitialised = true;
        }

        getSourceLinesStream().forEach(this::readLanguagesPropertiesFromLine);

        if (defaultLanguage == null && !languages.isEmpty()) {
            defaultLanguage = languages.get(0);
        }

        if (defaultLanguage != null && !languages.contains(defaultLanguage)) {
            throw new IllegalStateException("The default language \"" + defaultLanguage +
                    "\" is not defined within the \"" + PROPERTY_LANGUAGES +
                    "\" property: " + languages);
        }

        getSourceLinesStream().forEach(line -> line.readProperties(defaultLanguage));

        initDefaultWidgets(this.widgets);
        List<NRGWidget> declaredWidgets = NRGUtil.loadWidgets(widgetsProperty, null);
        this.widgets.addAll(declaredWidgets);
        this.inheritableWidgets.addAll(declaredWidgets);
        if (widgets != null) {
            this.widgets.addAll(widgets);
            this.callerWidgets.addAll(widgets);
            this.inheritableWidgets.addAll(widgets);
        }
        warnOnWidgetNameCollisions();
        printConfiguration();
    }

    /**
     * Emits a {@link LOG#warn(String, Object...) WARN} for each pair of registered widgets of
     * <em>different classes</em> that claim the same name — either as a primary
     * {@link NRGWidget#getName()} or via {@link NRGWidget#getAliases()}. The actual resolution
     * order remains last-registered-wins (the documented precedence model used by the
     * {@code --widgets} override path), so the warning is informational: it just makes the
     * shadowing visible. Same-class re-registration (the established "configured override"
     * pattern, e.g. passing {@code new ExecWidget(runner)} to swap the default) stays silent.
     */
    private void warnOnWidgetNameCollisions() {
        Map<String, NRGWidget> seen = new LinkedHashMap<>();
        for (NRGWidget w : widgets) {
            checkCollision(seen, w.getName(), w);
            for (String alias : w.getAliases()) {
                checkCollision(seen, alias, w);
            }
        }
    }

    private static void checkCollision(Map<String, NRGWidget> seen, String name, NRGWidget w) {
        NRGWidget prev = seen.put(name, w);
        if (prev != null && prev != w && prev.getClass() != w.getClass()) {
            LOG.warn("Widget name '{}' is declared by {} and {} — last-registered wins.",
                    name, prev.getClass().getName(), w.getClass().getName());
        }
    }

    public Stream<TemplateLine> getSourceLinesStream() {
        AtomicInteger counter = new AtomicInteger(0);
        return new BufferedReader(new StringReader(sourceFileBody))
                .lines()
                .map(s -> new TemplateLine(this, s, counter.getAndIncrement()));

    }

    private void readLanguagesPropertiesFromLine(TemplateLine line) {
        Map<String, String> raw = NRGUtil.extractRawPropertyMarkers(line.getLine());

        String lang = raw.get(PROPERTY_LANGUAGES);
        if (lang != null && !lang.isEmpty()) {
            languages = Arrays.stream(lang.split(",")).map(String::trim).collect(Collectors.toList());
        }
        String defaultLang = raw.get(PROPERTY_DEFAULT_LANGUAGE);
        if (defaultLang != null && !defaultLang.isEmpty()) {
            defaultLanguage = defaultLang;
        }
        String widgetsProp = raw.get(PROPERTY_WIDGETS);
        if (widgetsProp != null && !widgetsProp.isEmpty()) {
            widgetsProperty = widgetsProp;
        }
        String variantsProp = raw.get(PROPERTY_VARIANTS);
        if (variantsProp != null && !variantsProp.isEmpty()) {
            variants = Arrays.stream(variantsProp.split(",")).map(String::trim)
                    .filter(v -> !v.isEmpty()).collect(Collectors.toList());
        }
    }

    protected void initDefaultWidgets(List<NRGWidget> widgets) {
        widgets.add(new ImportWidget());
        widgets.add(new LanguagesWidget());
        widgets.add(new TableOfContentsWidget());
        widgets.add(new DateWidget());
        widgets.add(new TodoWidget());
        widgets.add(new AlertWidget());
        widgets.add(new BadgeWidget());
        widgets.add(new MathWidget());
        widgets.add(new ExecWidget());
        widgets.add(new FileTreeWidget());
        widgets.add(new IfWidget());
        widgets.add(new DetailsWidget());
    }

    private void printConfiguration() {
        if (LOG.isDebugEnabled()) {
            LOG.debug("Generator configuration:");
            for (Field field : getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    if (field.getName().equals("properties")) {
                        // Names only. A value may come from ${env.…} (a token, a password), and a
                        // debug log is routinely pasted into issues or kept by CI.
                        LOG.debug("properties (names only): {}", new TreeSet<>(properties.stringPropertyNames()));
                    } else if (!field.getName().equals("sourceFileBody") && !field.getName().equals("templateText")
                            && !field.getName().equals("sourceLineNumbers")) {
                        LOG.debug("{}: {}", field.getName(), Code.run(() -> field.get(this)));
                    }
                }
            }
        }
    }

    /**
     * Resolves a widget by name. Matches the widget's primary {@link NRGWidget#getName()}
     * or any entry in its {@link NRGWidget#getAliases()}. Iterates the widget list in
     * registration order with last-match-wins semantics so the documented precedence model
     * (API &gt; CLI &gt; template-property &gt; built-in defaults) keeps working across both
     * primary names and aliases.
     */
    public NRGWidget getWidget(String widgetName) {
        NRGWidget match = null;
        for (NRGWidget widget : getWidgets()) {
            if (widget.getName().equals(widgetName) || widget.getAliases().contains(widgetName)) {
                match = widget;
            }
        }
        return match;
    }

    public File getSourceFile() {
        return sourceFile;
    }

    /**
     * Line {@code i} of {@link #getSourceFileBody()} is line {@code getSourceLineNumbers().get(i)}
     * (1-based) of the template as written — ignore blocks shift the two apart.
     */
    public List<Integer> getSourceLineNumbers() {
        if (sourceLineNumbers == null) {
            sourceLineNumbers = Collections.unmodifiableList(IgnoreBlockStripper.keptLineNumbers(templateText));
        }
        return sourceLineNumbers;
    }

    /** Whether generation records a {@link SourceOrigin} per output line ({@code --locate}). */
    public boolean isCollectSourceMap() {
        return collectSourceMap;
    }

    public void setCollectSourceMap(boolean collectSourceMap) {
        this.collectSourceMap = collectSourceMap;
    }

    /**
     * Called by a widget whose multi-line output can be traced further than the widget's own
     * line (an {@code import}): one origin per line of the returned body, {@code null} for a
     * line the widget itself adds. The generator collects the report after rendering the line.
     */
    public void reportWidgetOrigins(List<SourceOrigin> origins) {
        if (collectSourceMap) {
            if (pendingWidgetOrigins == null) {
                pendingWidgetOrigins = new ArrayList<>();
            }
            pendingWidgetOrigins.add(origins);
        }
    }

    /** Returns and clears the reports made since the last call (never {@code null}). */
    List<List<SourceOrigin>> takeWidgetOrigins() {
        List<List<SourceOrigin>> taken = pendingWidgetOrigins == null
                ? Collections.<List<SourceOrigin>>emptyList() : pendingWidgetOrigins;
        pendingWidgetOrigins = null;
        return taken;
    }

    public File getRootSourceFile() {
        return rootSourceFile;
    }

    public void setRootSourceFile(File rootSourceFile) {
        this.rootSourceFile = rootSourceFile;
    }

    /**
     * Keys of the templates currently being rendered on the way down to this one, outermost
     * first and this one last. An import whose key is already in the chain is a cycle;
     * without this check a file that imports itself (directly or through others) recursed
     * until the stack overflowed.
     *
     * <p>A key is whatever identifies the imported text: {@link #importKey(File)} for a whole
     * local file, the same plus the selection for a region or line range, the URL for a
     * remote import.
     */
    public List<String> getImportChain() {
        return importChain != null ? importChain : Collections.singletonList(importKey(sourceFile));
    }

    /** Set on a child generator: the chain of the importing template plus the child's own key. */
    public void setImportChain(List<String> importChain) {
        this.importChain = importChain;
    }

    public static String importKey(File file) {
        return file == null ? "<memory>" : file.getAbsoluteFile().toPath().normalize().toString();
    }

    /**
     * The directory this template is confined to (see {@link ProjectRoot}). Detected from
     * the root source file on first use unless {@link #setProjectRoot(File)} was called.
     */
    public File getProjectRoot() {
        if (projectRoot == null) {
            projectRoot = ProjectRoot.detect(rootSourceFile);
        }
        return projectRoot;
    }

    /**
     * Applies to what is resolved from now on. The template's own property values were
     * rendered by the constructor; to confine them too, pass the root there.
     */
    public void setProjectRoot(File projectRoot) {
        this.projectRoot = projectRoot;
    }

    /**
     * Returns {@code file} if it lies inside the project root, otherwise throws
     * {@link ProjectRoot.OutsideProjectRootException}.
     *
     * @param what short description of the path's role for the error message.
     */
    public File requireInsideProjectRoot(File file, String what) {
        return ProjectRoot.require(getProjectRoot(), file, what);
    }

    public String getSourceFileBody() {
        return sourceFileBody;
    }

    public List<String> getLanguages() {
        return languages;
    }

    /**
     * Output variants declared with {@code nrg.variants}; empty when the template has none. A
     * template with variants is generated once per variant, each time in every language.
     */
    public List<String> getVariants() {
        return variants;
    }

    /** The variant being generated, or {@code null} for a template without variants. */
    public String getVariant() {
        return properties.getProperty(PROPERTY_VARIANT);
    }

    /**
     * Selects the variant to generate: lines tagged {@code <!--variant:…-->} are filtered for it,
     * output names gain it ({@code <variant>}, {@code nrg.variant.<name>.file}), and templates
     * read it as {@code ${nrg.variant}}.
     */
    public void setVariant(String variant) {
        if (variant == null) {
            properties.remove(PROPERTY_VARIANT);
        } else {
            properties.setProperty(PROPERTY_VARIANT, variant);
        }
    }

    public void setLanguages(List<String> languages) {
        this.languages = languages;
    }

    public String getDefaultLanguage() {
        return defaultLanguage;
    }

    public void setDefaultLanguage(String defaultLanguage) {
        this.defaultLanguage = defaultLanguage;
    }

    public List<NRGWidget> getWidgets() {
        return widgets;
    }

    public Properties getProperties() {
        return properties;
    }

    public boolean isAllowRemoteImports() {
        return Boolean.parseBoolean(properties.getProperty(PROPERTY_ALLOW_REMOTE_IMPORTS, "false"));
    }

    /**
     * True when the caller limited what {@code ${env.NAME}} may read ({@code --no-env},
     * {@code --env-allow}, {@code --sandbox}); only changes the wording of the "renders empty"
     * warning — the restriction itself lives in the {@link #getEnvProvider() env provider}.
     * Set by the caller only: a template cannot lift it.
     */
    public boolean isEnvRestricted() {
        return envRestricted || envProvider instanceof RestrictedEnvProvider;
    }

    /**
     * Marks an env provider that hides variables on purpose. Recognised from the moment the
     * config is built, so that property values rendered during construction already warn with
     * the right reason.
     */
    public interface RestrictedEnvProvider extends Function<String, String> {
    }

    public void setEnvRestricted(boolean envRestricted) {
        this.envRestricted = envRestricted;
    }

    /**
     * {@code --offline} / {@code --sandbox}: remote imports are refused whatever
     * {@code nrg.allowRemoteImports} says, except a {@code sha256}-pinned URL already in the cache.
     * Set by the caller only: a template cannot lift it.
     */
    public boolean isOffline() {
        return offline;
    }

    public void setOffline(boolean offline) {
        this.offline = offline;
    }

    public Path getCacheDir() {
        String configured = properties.getProperty(PROPERTY_CACHE_DIR);
        if (configured == null || configured.isEmpty()) {
            return Paths.get(System.getProperty("user.home"), ".nrg", "cache");
        }
        return Paths.get(configured);
    }

    public boolean isRequireSha256ForRemote() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY_REQUIRE_SHA256_FOR_REMOTE, "false"));
    }

    public boolean isRootGenerator() {
        return rootGenerator;
    }

    public void setRootGenerator(boolean rootGenerator) {
        this.rootGenerator = rootGenerator;
    }

    /**
     * Widgets the caller handed to the constructor (API, {@code --widgets}, the Maven
     * plugin), without the built-ins and without those this template declares itself.
     * A second generator over the <em>same</em> template is given these, so the template's
     * own {@code nrg.widgets} are not registered twice.
     */
    public List<NRGWidget> getCallerWidgets() {
        return Collections.unmodifiableList(callerWidgets);
    }

    /**
     * Every widget beyond the built-ins: declared by this template via {@code nrg.widgets}
     * or supplied by the caller. A generator for an <em>imported</em> template is given these,
     * so an imported file can use the same widgets as the file that imports it.
     */
    public List<NRGWidget> getInheritableWidgets() {
        return Collections.unmodifiableList(inheritableWidgets);
    }

    /**
     * Copies the settings that come from whoever started the run — not from any template —
     * into a generator created on this one's behalf (an imported template, the table of
     * contents' scan of the same template). These used to be dropped: a custom widget passed
     * on the command line was unknown inside an imported file, {@code exec} was refused there
     * even with {@code --allow-exec}, and an injected environment was replaced by the real
     * one.
     *
     * <p>Widgets are not covered here: they have to be passed to the child's constructor,
     * see {@link #getCallerWidgets()} and {@link #getInheritableWidgets()}.
     */
    /**
     * Configuration of a template imported by this one, set up the way {@code ImportWidget}
     * sets up its child generator — same run context, the parent's properties where the child
     * declares none — so that static tools ({@code --validate}, {@code --manifest}) resolve
     * descriptor paths and properties of a fragment exactly as generation does.
     */
    public GeneratorConfig forImportedTemplate(File importedFile, String body, List<NRGWidget> widgets) {
        GeneratorConfig child = new GeneratorConfig(importedFile, body, widgets,
                envProvider, null, null, null, getProjectRoot());
        passRunContextTo(child);
        getProperties().forEach((key, value) -> {
            if (!child.getProperties().containsKey(key)) {
                child.getProperties().setProperty(key.toString(), String.valueOf(value));
            }
        });
        return child;
    }

    public void passRunContextTo(GeneratorConfig child) {
        child.setVariant(getVariant());
        child.setCollectSourceMap(collectSourceMap);
        child.setEnvRestricted(envRestricted);
        child.setOffline(offline);
        child.setRootSourceFile(rootSourceFile);
        child.setProjectRoot(getProjectRoot());
        child.setEnvProvider(envProvider);
        child.setExecAllowed(execAllowed);
        child.setStructureScan(structureScan);
    }

    /**
     * True while the template is rendered only to read its structure (the table of contents
     * collects headings this way), not to produce output. Widgets with side effects must do
     * nothing in such a pass: the output is thrown away and the real pass does the work.
     */
    public boolean isStructureScan() {
        return structureScan;
    }

    public void setStructureScan(boolean structureScan) {
        this.structureScan = structureScan;
    }

    public boolean isExecAllowed() {
        return execAllowed;
    }

    public void setExecAllowed(boolean execAllowed) {
        this.execAllowed = execAllowed;
    }

    public Function<String, String> getEnvProvider() {
        return envProvider;
    }

    public void setEnvProvider(Function<String, String> envProvider) {
        this.envProvider = envProvider == null ? System::getenv : envProvider;
    }

    public Set<String> getWarnedMissingEnvVars() {
        return warnedMissingEnvVars;
    }

    public PomReader getPomReader() {
        if (!pomReaderInitialised) {
            pomReaderInitialised = true;
            if (pomReader == null) {
                pomReader = new DomPomReader(resolvePomFile());
            }
        }
        return pomReader;
    }

    public void setPomReader(PomReader pomReader) {
        this.pomReader = pomReader;
        this.pomReaderInitialised = true;
    }

    public Set<String> getWarnedMissingPomPaths() {
        return warnedMissingPomPaths;
    }

    /**
     * The files behind {@code ${kind.…}} references — {@code pom.xml}, {@code package.json}, or
     * {@code gradle.properties} plus the build script — resolved exactly as the readers resolve
     * them (honouring {@code nrg.pom.path} and friends). Files that do not exist are left out.
     * Used by {@code --manifest} to list what a template depends on.
     *
     * @param kind {@code pom}, {@code npm} or {@code gradle}
     * @throws ProjectRoot.OutsideProjectRootException when the configured path leaves the project root
     */
    public List<File> getDescriptorFiles(String kind) {
        List<File> files = new ArrayList<>();
        if ("pom".equals(kind)) {
            files.add(resolvePomFile());
        } else if ("npm".equals(kind)) {
            files.add(resolveNpmFile());
        } else if ("gradle".equals(kind)) {
            files.addAll(Arrays.asList(resolveGradleLocation()));
        }
        files.removeIf(f -> f == null || !f.isFile());
        return files;
    }

    private File resolvePomFile() {
        String configured = getProperties().getProperty(NRGConstants.PROPERTY_POM_PATH);
        File base = sourceFile == null ? new File(".").getAbsoluteFile() : sourceFile.getAbsoluteFile().getParentFile();
        if (StringUtils.isEmpty(configured)) {
            // The default sits next to the source file, but it may still be a link that
            // leads elsewhere — every file that is actually opened is checked.
            return requireInsideProjectRoot(new File(base, "pom.xml"), "pom.xml");
        }
        File requested = new File(configured);
        return requireInsideProjectRoot(
                requested.isAbsolute() ? requested : new File(base, configured), PROPERTY_POM_PATH);
    }

    public NpmReader getNpmReader() {
        if (!npmReaderInitialised) {
            npmReaderInitialised = true;
            if (npmReader == null) {
                npmReader = new JsonNpmReader(resolveNpmFile());
            }
        }
        return npmReader;
    }

    public void setNpmReader(NpmReader npmReader) {
        this.npmReader = npmReader;
        this.npmReaderInitialised = true;
    }

    public Set<String> getWarnedMissingNpmPaths() {
        return warnedMissingNpmPaths;
    }

    private File resolveNpmFile() {
        String configured = getProperties().getProperty(NRGConstants.PROPERTY_NPM_PATH);
        File base = sourceFile == null
                ? new File(".").getAbsoluteFile()
                : sourceFile.getAbsoluteFile().getParentFile();
        if (StringUtils.isEmpty(configured)) {
            return requireInsideProjectRoot(new File(base, "package.json"), "package.json");
        }
        File requested = new File(configured);
        return requireInsideProjectRoot(
                requested.isAbsolute() ? requested : new File(base, configured), PROPERTY_NPM_PATH);
    }

    public GradleReader getGradleReader() {
        if (!gradleReaderInitialised) {
            gradleReaderInitialised = true;
            if (gradleReader == null) {
                File[] files = resolveGradleLocation();
                gradleReader = new RegexGradleReader(files[0], files[1]);
            }
        }
        return gradleReader;
    }

    public void setGradleReader(GradleReader gradleReader) {
        this.gradleReader = gradleReader;
        this.gradleReaderInitialised = true;
    }

    public Set<String> getWarnedMissingGradlePaths() {
        return warnedMissingGradlePaths;
    }

    /**
     * Resolves the configured gradle location into a [propertiesFile, buildScriptFile] pair.
     * The configured value may be a directory (resolves both inside it) or an explicit file
     * (used as build script; sibling gradle.properties is included automatically).
     */
    private File[] resolveGradleLocation() {
        String configured = getProperties().getProperty(NRGConstants.PROPERTY_GRADLE_PATH);
        File base = sourceFile == null
                ? new File(".").getAbsoluteFile()
                : sourceFile.getAbsoluteFile().getParentFile();
        File anchor;
        if (StringUtils.isEmpty(configured)) {
            anchor = base;
        } else {
            File requested = new File(configured);
            anchor = requireInsideProjectRoot(
                    requested.isAbsolute() ? requested : new File(base, configured), PROPERTY_GRADLE_PATH);
        }
        if (anchor.isDirectory()) {
            File props = new File(anchor, "gradle.properties");
            File groovy = new File(anchor, "build.gradle");
            File kotlin = new File(anchor, "build.gradle.kts");
            File buildScript = groovy.isFile() ? groovy : (kotlin.isFile() ? kotlin : null);
            return new File[] { insideRootOrNull(props), insideRootOrNull(buildScript) };
        }
        File parent = anchor.getParentFile();
        File props = parent == null ? null : new File(parent, "gradle.properties");
        return new File[] { insideRootOrNull(props), insideRootOrNull(anchor) };
    }

    /**
     * Existing-file filter for the Gradle descriptors with the project-root check applied to
     * the file that is actually opened: the directory was checked already, but a file inside
     * it can itself be a link that leads elsewhere.
     */
    private File insideRootOrNull(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        return requireInsideProjectRoot(file, PROPERTY_GRADLE_PATH);
    }

    /**
     * Returns the {@link DiskFreezeIndex} for the given on-disk file, caching the result so
     * subsequent lookups for the same file (e.g. when regenerating multiple language variants)
     * reuse the parsed index instead of re-reading and re-parsing the file.
     *
     * <p>A {@code null} file is treated as "no on-disk source": the call delegates to
     * {@link DiskFreezeIndex#read(File)} and is not cached, so callers always get a fresh
     * empty index for the null case.
     *
     * @param file the on-disk file whose freeze index should be returned, or {@code null}
     *             to get a fresh empty index without caching.
     * @return the cached or freshly parsed {@link DiskFreezeIndex} for the file.
     */
    public DiskFreezeIndex getDiskFreezeIndex(File file) {
        if (file == null) {
            return DiskFreezeIndex.read(null);
        }
        DiskFreezeIndex existing = diskFreezeIndexCache.get(file);
        if (existing != null) {
            return existing;
        }
        DiskFreezeIndex fresh = DiskFreezeIndex.read(file);
        diskFreezeIndexCache.put(file, fresh);
        return fresh;
    }

    public Set<String> getWarnedMissingFreezeIds() {
        return warnedMissingFreezeIds;
    }
}
