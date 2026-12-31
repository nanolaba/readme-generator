## ${en:'Usage', ru:'Способы запуска программы'}

### ${en:'Using the Command Line Interface', ru:'Запуск из командной строки'}

${name} написан на Java и требует для запуска версии **Java 8** и выше.<!--ru-->
[Установите](https://www.java.com/en/download/) Java, если она отсутствует у вас в системе.<!--ru-->
${name} is written in Java and requires **Java 8** or higher to run.<!--en-->
[Install](https://www.java.com/en/download/) Java if it’s not already present on your system.<!--en-->

[Скачайте](https://github.com/nanolaba/readme-generator/releases/tag/v${stableVersion}) последнюю <!--ru-->
стабильную версию.<!--ru-->
[Download](https://github.com/nanolaba/readme-generator/releases/tag/v${stableVersion}) the latest<!--en-->
stable version.<!--en-->

Разархивируйте скачанный архив. В Unix-подобных системах сделайте файл `nrg.sh` <!--ru-->
исполняемым:<!--ru-->
Unzip the downloaded archive. On a Unix-like system, make `nrg.sh` executable:<!--en-->

```bash
chmod +x nrg.sh  
```

Запустите программу, чтобы сгенерировать файлы:<!--ru-->
Run the program to generate the files:<!--en-->

```bash
nrg -f /path/to/README.src.md
```

Чтобы посмотреть список опций, наберите:<!--ru-->
To list the available options, type:<!--en-->

```bash
nrg --help
```

#### ${en:'Pinned wrapper: nrgw', ru:'Обёртка nrgw с закреплённой версией'}

`nrg --init-wrapper` writes three files into the current directory: `nrgw`, `nrgw.cmd` and<!--en-->
`.nrg/wrapper.properties` with the release version and the sha256 of its zip. Commit them, and<!--en-->
anyone who clones the repository (a contributor, a CI job, a coding agent in a fresh sandbox)<!--en-->
runs that exact NRG with one command and nothing installed but Java, the same idea as `mvnw` / `gradlew`:<!--en-->
`nrg --init-wrapper` записывает в текущий каталог три файла: `nrgw`, `nrgw.cmd` и<!--ru-->
`.nrg/wrapper.properties` с версией релиза и sha256 его архива. Закоммитьте их, и любой, кто<!--ru-->
склонирует репозиторий (контрибьютор, задача CI, ИИ-агент в свежей песочнице), запустит именно<!--ru-->
эту версию NRG одной командой, установив только Java. Та же идея, что у `mvnw` / `gradlew`:<!--ru-->

```bash
nrg --init-wrapper --wrapper-version ${stableVersion}
./nrgw -f README.src.md        # nrgw.cmd -f README.src.md on Windows
```

On the first run the wrapper downloads the release zip from GitHub into `~/.nrg/wrapper/<version>/`<!--en-->
(`NRG_WRAPPER_HOME` overrides the location), checks it against the pinned sha256 and runs it;<!--en-->
later runs work offline. A missing Java, a failed download or a checksum mismatch stops it with<!--en-->
exit code `69`; otherwise it exits with NRG's own code. `--wrapper-version` defaults to the running<!--en-->
NRG's version, and the checksum is taken from the `.sha256` file published with the release unless<!--en-->
`--wrapper-sha256 <hex>` names it. Run `--init-wrapper` again to move to another release.<!--en-->
При первом запуске обёртка скачивает архив релиза с GitHub в `~/.nrg/wrapper/<version>/`<!--ru-->
(место переопределяет `NRG_WRAPPER_HOME`), сверяет его с закреплённым sha256 и запускает;<!--ru-->
дальнейшие запуски работают без сети. Если нет Java, загрузка не удалась или не совпала контрольная<!--ru-->
сумма, обёртка завершается с кодом `69`; иначе — с кодом самого NRG. По умолчанию `--wrapper-version` —<!--ru-->
версия запущенного NRG, а контрольная сумма берётся из файла `.sha256`, опубликованного с релизом,<!--ru-->
если её не указать через `--wrapper-sha256 <hex>`. Чтобы перейти на другой релиз, запустите `--init-wrapper` ещё раз.<!--ru-->

#### ${en:'Verifying generated files (CI mode)', ru:'Проверка сгенерированных файлов (режим CI)'}

`--check` verifies that files on disk match what NRG would<!--en-->
generate right now. The flag is meant for CI / pre-commit hooks:<!--en-->
no files are written, a missing or out-of-date target file prints<!--en-->
a diff to stderr, and the process exits with status `1`.<!--en-->
Флаг `--check` проверяет, что файлы на диске совпадают с тем, что<!--ru-->
NRG сгенерировал бы прямо сейчас. Режим предназначен для CI / pre-commit:<!--ru-->
файлы не записываются, при отсутствии или расхождении выводится diff<!--ru-->
в stderr, процесс завершается с кодом `1`.<!--ru-->

The diff shows generated content, so anything a template pulls in, including values of `\${env.NAME}`, ends up in the CI log when the check fails. Keep secrets out of templates.<!--en-->
В diff попадает сгенерированное содержимое, поэтому всё, что шаблон подтягивает, — включая значения `\${env.NAME}` — при провале проверки окажется в логе CI. Не используйте секреты в шаблонах.<!--ru-->

```bash
nrg --check -f README.src.md && echo "README is up to date"
```

`--check` validates every language configured via `nrg.languages`<!--en-->
and is mutually exclusive with `--stdout`.<!--en-->
`--check` проверяет все языки, заявленные в `nrg.languages`, и<!--ru-->
несовместим с флагом `--stdout`.<!--ru-->

`--check-paths <pattern>` (repeatable) limits the check to outputs whose<!--en-->
path matches one of the supplied glob patterns. Patterns use the same<!--en-->
`glob:` syntax as source file globs (`**/` matches zero or more<!--en-->
directories) and are resolved against the current working directory.<!--en-->
Outputs that don't match any pattern are left out of both the diff and<!--en-->
the missing-file check — useful when only some generated files are tracked<!--en-->
in git and the rest are regenerated by a bot. A pattern that matches<!--en-->
nothing prints a stderr `WARN` (still exits `0`) so typos do not silently<!--en-->
disable the check. `--check-paths` requires `--check`.<!--en-->
`--check-paths <шаблон>` (повторяемый) ограничивает проверку выходными<!--ru-->
файлами, путь которых совпадает с одним из указанных glob-шаблонов.<!--ru-->
Синтаксис `glob:` у них тот же, что у glob-паттернов исходных<!--ru-->
файлов (`**/` соответствует нулю и более каталогов), а отсчитываются<!--ru-->
они от текущего каталога. Выходные файлы, не попавшие ни<!--ru-->
под один шаблон, пропускаются и в diff, и в проверке наличия — удобно,<!--ru-->
когда часть сгенерированных файлов лежит в git, а остальные регенерирует<!--ru-->
бот. Шаблон без совпадений печатает `WARN` в stderr (код выхода всё равно<!--ru-->
`0`), чтобы опечатка не отключала проверку молча. `--check-paths`<!--ru-->
требует `--check`.<!--ru-->

```bash
nrg --check --check-paths README.md -f README.src.md
```

#### ${en:'Validating source templates', ru:'Валидация исходных шаблонов'}

`--validate` scans the template (and every reachable<!--en-->
`\${widget:import}`-imported template) for authoring mistakes without<!--en-->
generating any output. Errors:<!--en-->
Флаг `--validate` сканирует шаблон (и все импортируемые через<!--ru-->
`\${widget:import}` шаблоны) на типичные ошибки авторов, ничего не<!--ru-->
генерируя. Ошибки:<!--ru-->

- unregistered widget names (`\${widget:doesNotExist}`),<!--en-->
- parameters a built-in widget does not have (`\${widget:toc(maxDepth='2')}` — the parameter is `max-depth`),<!--en-->
- language markers `<\!--xx-->` whose code is not in `nrg.languages`,<!--en-->
- `\${widget:import(path='...')}` paths that do not exist on disk or leave the project root,<!--en-->
- unbalanced `<\!--nrg.ignore.begin-->` / `<\!--nrg.ignore.end-->` pairs,<!--en-->
- unclosed or stray block widgets (`\${widget:if(...)}` without `\${widget:endIf}`, a lone `\${widget:endDetails}`),<!--en-->
- a `\${name}` reference that is not declared but is one or two edits away from a property that is (`\${stableVerison}`),<!--en-->
- a missing translation: a run of language-tagged lines (blank lines do not end it) that has no line for one of the languages, or a `\${en:'…'}` construct without an entry for a language the line is shown in, or with an entry for an undeclared one.<!--en-->
- незарегистрированные имена виджетов (`\${widget:doesNotExist}`),<!--ru-->
- параметры, которых нет у встроенного виджета (`\${widget:toc(maxDepth='2')}` — параметр называется `max-depth`),<!--ru-->
- языковые маркеры `<\!--xx-->`, чей код отсутствует в `nrg.languages`,<!--ru-->
- пути в `\${widget:import(path='...')}`, которых нет на диске или которые выходят за корень проекта,<!--ru-->
- несбалансированные пары `<\!--nrg.ignore.begin-->` / `<\!--nrg.ignore.end-->`,<!--ru-->
- незакрытые или одинокие блочные виджеты (`\${widget:if(...)}` без `\${widget:endIf}`, отдельный `\${widget:endDetails}`),<!--ru-->
- ссылка `\${name}` на необъявленное свойство, отличающаяся на одну-две правки от объявленного (`\${stableVerison}`),<!--ru-->
- пропущенный перевод: серия строк с языковыми маркерами (пустые строки её не прерывают), где нет строк для одного из языков, или конструкция `\${en:'…'}` без записи для языка, в котором выводится строка, либо с записью для необъявленного языка.<!--ru-->

Warnings (reported, but the exit status stays `0`):<!--en-->
Предупреждения (выводятся, но код возврата остаётся `0`):<!--ru-->

- translations whose structure differs: inside a run of tagged lines one language has a heading, list item, table row, code block or paragraph that another one lacks (a warning, because translations legitimately wrap text differently),<!--en-->
- any other undefined `\${name}` — it stays in the output as written, which is right for a shell example like `\${HOME}` and wrong for a forgotten property,<!--en-->
- `\${pom.…}` / `\${npm.…}` / `\${gradle.…}` without a `:fallback` that the descriptor does not define, so it renders empty,<!--en-->
- <code>&lt;!--&#92;@nrg.languages=...--&gt;</code> and other `nrg.*` keys written with the cosmetic `\@` escape — such a line still declares the property (see [Backslash escapes](#backslash-escapes)); write <code>&lt;&#92;!--@...--&gt;</code> to show it in an example.<!--en-->
- переводы с разной структурой: внутри серии строк с маркерами у одного языка есть заголовок, пункт списка, строка таблицы, блок кода или абзац, которого нет у другого (предупреждение, потому что переводы вправе переносить текст по-разному),<!--ru-->
- любой другой необъявленный `\${name}` — он остаётся в выводе как есть, что правильно для shell-примера вроде `\${HOME}` и неправильно для забытого свойства,<!--ru-->
- `\${pom.…}` / `\${npm.…}` / `\${gradle.…}` без `:fallback`, которых нет в дескрипторе, — они рендерятся пустыми,<!--ru-->
- <code>&lt;!--&#92;@nrg.languages=...--&gt;</code> и другие ключи `nrg.*`, записанные с косметическим экранированием `\@`, — такая строка всё равно объявляет свойство (см. [«Обратные слэши и экранирование»](#обратные-слэши-и-экранирование)); чтобы показать её в примере, пишите <code>&lt;&#92;!--@...--&gt;</code>.<!--ru-->

```bash
nrg --validate -f README.src.md && echo "Template is clean"
```

Each diagnostic is printed as `ERROR: file.src.md:LINE: message` or<!--en-->
`WARNING: file.src.md:LINE: message`; where there is an obvious fix, the<!--en-->
message ends with it (`unknown widget 'tocc'; did you mean 'toc'?`).<!--en-->
With no diagnostics, NRG exits silently with status `0`. All diagnostics<!--en-->
go to stderr; the process exits with status `2` when at least one of them<!--en-->
is an error. An import with `run-generator='false'` is only checked for<!--en-->
existence; its content is not a template. `--validate` is mutually<!--en-->
exclusive with `--check` and `--stdout`.<!--en-->
Каждое сообщение печатается в формате `ERROR: file.src.md:LINE: text` или<!--ru-->
`WARNING: file.src.md:LINE: text`; если исправление очевидно, сообщение<!--ru-->
заканчивается им (`unknown widget 'tocc'; did you mean 'toc'?`). Без<!--ru-->
диагностик NRG молча завершается с кодом `0`. Все сообщения печатаются<!--ru-->
в stderr; процесс завершается с кодом `2`, если среди них есть хотя бы<!--ru-->
одна ошибка. Импорт с `run-generator='false'` проверяется только на<!--ru-->
наличие файла: его содержимое — не шаблон. `--validate`<!--ru-->
несовместим с `--check` и `--stdout`.<!--ru-->

A line meant for one language only is left out of the translation checks with<!--en-->
`<\!--nrg.parity.ignore-->` (the marker is removed from the output);<!--en-->
`<\!--\@nrg.validate.parity=false-->` turns them off for a template and the files it imports.<!--en-->
Строку, предназначенную только для одного языка, исключают из проверки переводов<!--ru-->
маркером `<\!--nrg.parity.ignore-->` (из вывода он удаляется);<!--ru-->
`<\!--\@nrg.validate.parity=false-->` отключает эти проверки для шаблона и импортируемых им файлов.<!--ru-->

#### ${en:'Translations that fell behind', ru:'Отставшие переводы'}

`--validate` notices a missing translation, not an outdated one: the English sentence is<!--en-->
rewritten, the Russian line next to it stays as it was, and every check is green.<!--en-->
`--stale-translations <git-ref>` compares each template and the template fragments it imports<!--en-->
with their version at a git revision (typically the base of a pull request) and reports every<!--en-->
translation group, and every `\${en:'…', ru:'…'}` construct, where some languages changed and<!--en-->
others did not, with the old and the new text of the changed side:<!--en-->
`--validate` замечает пропущенный перевод, но не устаревший: английское предложение переписали,<!--ru-->
русская строка рядом осталась прежней, и все проверки зелёные. `--stale-translations <git-ref>`<!--ru-->
сравнивает каждый шаблон и импортируемые им фрагменты с их версией в git-ревизии — обычно с<!--ru-->
базой pull request — и сообщает о каждой группе переводов и каждой конструкции<!--ru-->
`\${en:'…', ru:'…'}`, где одни языки изменились, а другие нет, показывая старый и новый текст<!--ru-->
изменённой стороны:<!--ru-->

```text
$ nrg --stale-translations origin/main -f README.src.md
docs/Overview.src.md:22-25: 'en' changed since origin/main, 'ru' did not
    en was: Fast README generator
    en now: Fast and safe README generator
```

The run exits with `1` when it reports anything, so it works as a pull request gate (the<!--en-->
checkout needs the history: `fetch-depth: 0`). A one-sided edit that needs no counterpart (a<!--en-->
typo fix) is acknowledged with `<\!--nrg.translation.ok-->` on the line (removed from the output).<!--en-->
`--format json` prints `{"findings": [{"file", "line", "lastLine", "kind", "changed", "unchanged", "old", "new"}]}`.<!--en-->
Запуск завершается с кодом `1`, если что-то найдено, поэтому подходит как проверка pull request<!--ru-->
(для checkout нужна история: `fetch-depth: 0`). Одностороннюю правку, которой не нужна пара, — например,<!--ru-->
исправление опечатки — подтверждают маркером `<\!--nrg.translation.ok-->` в строке (из вывода он удаляется).<!--ru-->
`--format json` печатает `{"findings": [{"file", "line", "lastLine", "kind", "changed", "unchanged", "old", "new"}]}`.<!--ru-->

#### ${en:'Print to stdout', ru:'Вывод в stdout'}

`--stdout` prints the generated output to standard output instead<!--en-->
of writing files to disk. With `--language <code>` it prints<!--en-->
only that language; without it, every language is printed,<!--en-->
prefixed with a separator line like `=== README.ru.md ===`<!--en-->
so the output can be split by downstream tools. For a template with<!--en-->
[output variants](#output-variants), `--variant <name>` prints only that variant;<!--en-->
a name the template does not declare is reported on stderr and the file is skipped.<!--en-->
Флаг `--stdout` перенаправляет сгенерированный вывод в stdout,<!--ru-->
файлы на диск при этом не создаются. С `--language <код>`<!--ru-->
печатается только этот язык; без него выводятся все языки,<!--ru-->
и перед каждым стоит строка-разделитель вида `=== README.ru.md ===`,<!--ru-->
чтобы вывод можно было разрезать во внешних инструментах. Для шаблона<!--ru-->
с [вариантами вывода](#варианты-вывода) `--variant <имя>` печатает только этот вариант;<!--ru-->
об имени, которого шаблон не объявляет, NRG сообщает в stderr и пропускает файл.<!--ru-->

```bash
nrg --stdout -f README.src.md
nrg --stdout --language en -f README.src.md
nrg --stdout --variant claude -f AGENTS.src.md
```

`--language` and `--variant` work only with `--stdout`; on their own they<!--en-->
log a warning and are ignored.<!--en-->
Флаги `--language` и `--variant` работают только вместе с `--stdout`; без него<!--ru-->
NRG выводит предупреждение и игнорирует их.<!--ru-->

#### ${en:'Machine-readable output', ru:'Машиночитаемый вывод'}

`--format json` turns a run into one JSON document on stdout — for coding agents,<!--en-->
hooks and CI steps that need to know what happened without parsing log lines.<!--en-->
Logging moves to stderr (the `--check` diff stays there too). It works with<!--en-->
generation, `--check` and `--validate`, and cannot be combined with `--stdout`.<!--en-->
`--format json` превращает запуск в один JSON-документ в stdout — для ИИ-агентов,<!--ru-->
хуков и шагов CI, которым нужно знать, что произошло, не разбирая строки лога.<!--ru-->
Логирование уходит в stderr (туда же по-прежнему печатается diff `--check`).<!--ru-->
Режим работает с генерацией, `--check` и `--validate` и несовместим с `--stdout`.<!--ru-->

```bash
nrg --check --format json -f README.src.md
```

```json
{
  "version": "${devVersion}",
  "mode": "check",
  "ok": false,
  "exitCode": 1,
  "files": [
    {"source": "README.src.md", "output": "README.md", "language": "en", "status": "ok"},
    {"source": "README.src.md", "output": "README.ru.md", "language": "ru", "status": "stale"}
  ],
  "diagnostics": [
    {"severity": "error", "code": "unknown-widget", "file": "docs/Widgets.src.md", "line": 12, "message": "unknown widget 'tocc'", "hint": "did you mean 'toc'?"}
  ]
}
```

- `files[].status`: `written` / `unchanged` (generation), `ok` / `stale` / `missing` (`--check`), `ok` / `invalid` (`--validate`, one entry per source file).<!--en-->
- `diagnostics[].code` is stable — match on it, not on `message`: `unknown-widget`, `unknown-parameter`, `undeclared-language`, `import-not-found`, `import-unreadable`, `import-outside-root`, `unbalanced-ignore`, `unbalanced-block`, `undefined-variable`, `unresolved-reference`, `cosmetic-escape`, `missing-translation`, `language-construct`, `structure-mismatch`, `freeze-block`, `file-name-pattern`, `generation-failed`, `source-not-found`, `check-paths-unmatched`, `config-error`, `descriptor-error`. `hint` is the suggested fix or `null`.<!--en-->
- Paths are relative to the working directory, with `/` separators.<!--en-->
- On a usage error (exit code `64`) nothing is written to stdout; the message is on stderr.<!--en-->
- `files[].status`: `written` / `unchanged` (генерация), `ok` / `stale` / `missing` (`--check`), `ok` / `invalid` (`--validate`, по записи на исходный файл).<!--ru-->
- `diagnostics[].code` стабилен — ориентируйтесь на него, а не на `message`: `unknown-widget`, `unknown-parameter`, `undeclared-language`, `import-not-found`, `import-unreadable`, `import-outside-root`, `unbalanced-ignore`, `unbalanced-block`, `undefined-variable`, `unresolved-reference`, `cosmetic-escape`, `missing-translation`, `language-construct`, `structure-mismatch`, `freeze-block`, `file-name-pattern`, `generation-failed`, `source-not-found`, `check-paths-unmatched`, `config-error`, `descriptor-error`. `hint` — предлагаемое исправление или `null`.<!--ru-->
- Пути указаны относительно рабочего каталога, с разделителем `/`.<!--ru-->
- При ошибке в аргументах (код `64`) в stdout ничего не пишется; сообщение — в stderr.<!--ru-->

`--format github` prints the same findings as GitHub Actions workflow commands<!--en-->
(`::error file=…,line=…::…`, `::warning …`), so a CI step shows them next to the<!--en-->
offending lines of a pull request; a stale or missing output is reported on the output file.<!--en-->
`--format github` печатает те же находки как команды GitHub Actions<!--ru-->
(`::error file=…,line=…::…`, `::warning …`) — шаг CI показывает их прямо у нужных<!--ru-->
строк pull request; устаревший или отсутствующий выходной файл отмечается на нём самом.<!--ru-->

```bash
nrg --validate --format github "**/*.src.md"
```

#### ${en:'Exit codes', ru:'Коды возврата'}

| ${en:'Code', ru:'Код'} | ${en:'Meaning', ru:'Значение'} |
|:-:|---|
| `0` | ${en:'Success. Warnings alone do not change it.', ru:'Успех. Одни лишь предупреждения на него не влияют.'} |
| `1` | ${en:'`--check`: a generated file differs from the template or is missing — regenerate.', ru:'`--check`: сгенерированный файл расходится с шаблоном или отсутствует — перегенерируйте.'} |
| `2` | ${en:'A template is invalid (`--validate` found an error) or generation failed — fix the template.', ru:'Шаблон некорректен (`--validate` нашёл ошибку) или генерация не удалась — исправьте шаблон.'} |
| `64` | ${en:'The command line is wrong: unknown or conflicting options, a source file that does not exist, patterns that match nothing.', ru:'Неверная командная строка: неизвестные или конфликтующие опции, несуществующий исходный файл, паттерны без совпадений.'} |

With several source files the run exits with the highest code among them. A failed<!--en-->
text-mode `--check` ends with the command that fixes it (`Regenerate with: nrg -f README.src.md`).<!--en-->
При нескольких исходных файлах запуск завершается с наибольшим из их кодов. Неудачный<!--ru-->
`--check` в текстовом режиме заканчивается командой, которая всё исправит (`Regenerate with: nrg -f README.src.md`).<!--ru-->

#### ${en:'What a template writes and reads', ru:'Что шаблон пишет и читает'}

Four read-only queries answer what a tool has to know before it edits a file:<!--en-->
Четыре запроса только на чтение отвечают на вопросы, которые инструмент задаёт, прежде чем<!--ru-->
править файл:<!--ru-->

```bash
nrg --manifest                          # outputs and inputs of every template
nrg --is-generated README.ru.md         # exit 0 and print README.src.md; exit 1 for a file NRG does not write
nrg --affected docs/Overview.src.md     # templates to regenerate after this file changed
nrg --locate README.ru.md:340           # the template line that produces line 340
```

`--locate FILE:LINE` (or `FILE:FIRST-LAST`) renders the template behind the file and prints, for<!--en-->
each line, where it comes from — the line to edit and the chain of imports that led there:<!--en-->
`--locate FILE:LINE` (или `FILE:FIRST-LAST`) рендерит шаблон, из которого получается файл, и для<!--ru-->
каждой строки печатает, откуда она взялась, — строку, которую нужно править, и цепочку импортов:<!--ru-->

```text
README.ru.md:340: docs/Launching.src.md:45 <- imported at README.src.md:36
README.ru.md:64: README.src.md:32 (widget tableOfContents)
README.ru.md:1: head comment
```

A line a widget produced and that cannot be traced further names the widget's own line;<!--en-->
lines of a frozen region name its opening marker. `--format json` prints<!--en-->
`{"lines": [{"line", "text", "origin": {"file", "line", "widget", "note", "importChain"}}]}`.<!--en-->
The position refers to the file as NRG would generate it now, so regenerate first if it is stale.<!--en-->
Строка, которую создал виджет и которую дальше не проследить, указывает на строку самого виджета;<!--ru-->
строки замороженной области — на её открывающий маркер. `--format json` печатает<!--ru-->
`{"lines": [{"line", "text", "origin": {"file", "line", "widget", "note", "importChain"}}]}`.<!--ru-->
Номер строки относится к файлу в том виде, в каком NRG сгенерировал бы его сейчас, поэтому устаревший файл сначала перегенерируйте.<!--ru-->

- `--manifest` lists, for each template, the output file of every language and its inputs: the template, every file it imports (transitively), the directories `fileTree` lists and the descriptors behind `\${pom.…}` / `\${npm.…}` / `\${gradle.…}`. What cannot be listed as a file is reported as `dynamic`: `url:…` (remote import), `exec:…`, `env:NAME`, `date`. `--format json` prints `{"templates": [{"source", "outputs", "inputs", "dynamic"}]}`.<!--en-->
- `--is-generated <file>` exits `0` and prints the template when the file is an output, `1` otherwise.<!--en-->
- `--affected <file>…` prints the templates that read any of the files; a file inside a directory listed by `fileTree` counts. The output can be passed straight back to NRG: `nrg $(nrg --affected docs/Overview.src.md)`.<!--en-->
- `--manifest` для каждого шаблона перечисляет выходной файл каждого языка и входы: сам шаблон, все импортируемые им файлы (транзитивно), каталоги, которые показывает `fileTree`, и дескрипторы за `\${pom.…}` / `\${npm.…}` / `\${gradle.…}`. То, что нельзя назвать файлом, выводится как `dynamic`: `url:…` (удалённый импорт), `exec:…`, `env:NAME`, `date`. С `--format json` печатается `{"templates": [{"source", "outputs", "inputs", "dynamic"}]}`.<!--ru-->
- `--is-generated <file>` завершается с кодом `0` и печатает шаблон, если файл — результат генерации, иначе с кодом `1`.<!--ru-->
- `--affected <file>…` печатает шаблоны, которые читают любой из файлов; файл внутри каталога, который показывает `fileTree`, тоже считается. Вывод можно сразу передать NRG: `nrg $(nrg --affected docs/Overview.src.md)`.<!--ru-->

The templates are the source files given with `-f` or as arguments; without them NRG takes every<!--en-->
`*.src.md` below the current directory that no other template imports (hidden directories,<!--en-->
`node_modules`, `target` and `build` are skipped).<!--en-->
Шаблоны — это исходные файлы, переданные через `-f` или аргументами; без них NRG берёт все<!--ru-->
`*.src.md` ниже текущего каталога, которые не импортирует другой шаблон (скрытые каталоги,<!--ru-->
`node_modules`, `target` и `build` пропускаются).<!--ru-->

#### ${en:'Logging verbosity', ru:'Уровень логирования'}

`--log-level` sets how much NRG prints to the console. Accepted<!--en-->
values are `trace`, `debug`, `info` (default), `warn`, and `error`;<!--en-->
each level suppresses messages below it. Without `--log-level`, NRG reads<!--en-->
the environment variable `NRG_LOG_LEVEL`, which<!--en-->
is convenient for CI and the Maven plugin. An invalid value stops the<!--en-->
run with a usage error on stderr.<!--en-->
`--log-level` задаёт, сколько NRG выводит в консоль. Допустимые значения —<!--ru-->
`trace`, `debug`, `info` (по умолчанию), `warn`, `error`; каждый уровень<!--ru-->
подавляет сообщения ниже по важности. Если флаг не задан, используется<!--ru-->
переменная окружения `NRG_LOG_LEVEL` — удобно для CI и Maven-плагина.<!--ru-->
С неизвестным значением NRG завершается и печатает ошибку в stderr.<!--ru-->

```bash
nrg --log-level warn -f /path/to/README.src.md
NRG_LOG_LEVEL=warn nrg -f /path/to/README.src.md
```

#### ${en:'Customising output filenames', ru:'Настройка имён выходных файлов'}

`--file-name-pattern <PATTERN>` overrides the output filename layout.<!--en-->
Placeholders: `<base>` (source filename without `.src.md`), `<lang>` (language<!--en-->
code as written), `<LANG>` (uppercased). Patterns may contain `/` separators;<!--en-->
intermediate directories are created on demand. Equivalent to setting<!--en-->
`<\!--\@nrg.fileNamePattern=PATTERN-->` in the template; the CLI flag wins.<!--en-->
Use `--default-language-file-name-pattern <PATTERN>` to override the default<!--en-->
language only (mirrors `<\!--\@nrg.defaultLanguageFileNamePattern=PATTERN-->`).<!--en-->
Per-language overrides (`<\!--\@nrg.fileNamePattern.<lang>=...-->`) are<!--en-->
template-only.<!--en-->
Флаг `--file-name-pattern <PATTERN>` переопределяет схему имени выходного<!--ru-->
файла. Плейсхолдеры: `<base>` (имя исходного файла без `.src.md`), `<lang>`<!--ru-->
(код языка как есть), `<LANG>` (в верхнем регистре). Паттерн может содержать<!--ru-->
`/` — недостающие каталоги создаются автоматически. Эквивалент свойства<!--ru-->
`<\!--\@nrg.fileNamePattern=PATTERN-->`; приоритет у CLI-флага.<!--ru-->
Флаг `--default-language-file-name-pattern <PATTERN>` переопределяет только<!--ru-->
язык по умолчанию (аналог `<\!--\@nrg.defaultLanguageFileNamePattern=PATTERN-->`).<!--ru-->
Переопределения для отдельных языков (`<\!--\@nrg.fileNamePattern.<lang>=...-->`)<!--ru-->
доступны только в шаблоне.<!--ru-->

```bash
nrg --file-name-pattern '<base>_<LANG>.md' -f README.src.md
nrg --file-name-pattern 'docs/<lang>/<base>.md' --default-language-file-name-pattern '<base>.md' -f README.src.md
```

#### ${en:'Project root', ru:'Корень проекта'}

A template is confined to a **project root**: every path it names must stay inside that directory — the output files it asks for, the files it imports (`import`), the directories it lists (`fileTree`), and the descriptors behind `\${pom.*}` / `\${npm.*}` / `\${gradle.*}` (`nrg.pom.path`, `nrg.npm.path`, `nrg.gradle.path`).<!--en-->
The root is the nearest ancestor of the source file that contains a `.git` entry, or the source file's own directory when there is none. It is never taken from the template.<!--en-->
A path that resolves outside the root (for example `../../somewhere/<base>.md` as a file name pattern, or `path='../../other-project/file.md'` in an import) stops the run with an error; nothing is read from there and nothing is written. `--validate` reports such imports as errors without opening the files.<!--en-->
This is what keeps a template you did not write (a pull request, a freshly cloned repository) from copying your files into a README or overwriting files on your machine. Environment variables are a different matter: `\${env.NAME}` reads any variable of the process, so run untrusted templates with `--sandbox` (see [Untrusted templates](#untrusted-templates)).<!--en-->
If your layout legitimately needs a wider root, name it explicitly with `--root <dir>` (Maven plugin: `<root>`, GitHub Action: `root`).<!--en-->
Шаблон ограничен **корнем проекта**: любой путь, который он называет, должен оставаться внутри этого каталога — выходные файлы, импортируемые файлы (`import`), перечисляемые каталоги (`fileTree`) и дескрипторы, стоящие за `\${pom.*}` / `\${npm.*}` / `\${gradle.*}` (`nrg.pom.path`, `nrg.npm.path`, `nrg.gradle.path`).<!--ru-->
Корень — ближайший предок исходного файла, содержащий `.git`, а если такого нет — каталог самого исходного файла. Из шаблона корень задать нельзя.<!--ru-->
Путь, выводящий за пределы корня (например, `../../somewhere/<base>.md` в паттерне имени файла или `path='../../other-project/file.md'` в импорте), останавливает запуск с ошибкой: оттуда ничего не читается и туда ничего не записывается. `--validate` сообщает о таких импортах как об ошибках, не открывая файлы.<!--ru-->
Именно это не даёт чужому шаблону — из pull request или только что склонированного репозитория — скопировать ваши файлы в README или перезаписать файлы на вашей машине. С переменными окружения иначе: `\${env.NAME}` читает любую переменную процесса — недоверенные шаблоны запускайте с `--sandbox` (см. [«Недоверенные шаблоны»](#недоверенные-шаблоны)).<!--ru-->
Если структуре проекта действительно нужен более широкий корень, задайте его явно: `--root <dir>` (Maven-плагин: `<root>`, GitHub Action: `root`).<!--ru-->

```bash
nrg --root /path/to/workspace -f docs/README.src.md
```

#### ${en:'Untrusted templates', ru:'Недоверенные шаблоны'}

The project root keeps a template away from your files. Two switches, set on the command line<!--en-->
only (no template property can turn them off), close the remaining channels when you run NRG on<!--en-->
a template you did not write, such as a pull request:<!--en-->
Корень проекта не подпускает шаблон к вашим файлам. Два переключателя, задаваемые только в<!--ru-->
командной строке — никакое свойство шаблона их не отключит, — закрывают оставшиеся каналы, когда<!--ru-->
NRG запускается на шаблоне, который писали не вы, например из pull request:<!--ru-->

- `--no-env` — templates cannot read environment variables: every `\${env.NAME}` renders its fallback or nothing. `--env-allow NAME,PREFIX_*` makes only the listed variables visible.<!--en-->
- `--offline` — remote imports are refused even when the template sets `nrg.allowRemoteImports=true`; a `sha256`-pinned URL that is already in the cache with matching bytes is still served from it.<!--en-->
- `--sandbox` — both of the above; it cannot be combined with `--allow-exec`.<!--en-->
- `--no-env` — шаблоны не видят переменные окружения: каждый `\${env.NAME}` выводит свой fallback или ничего. `--env-allow NAME,PREFIX_*` открывает только перечисленные переменные.<!--ru-->
- `--offline` — удалённый импорт отклоняется, даже если шаблон задаёт `nrg.allowRemoteImports=true`; URL, закреплённый по `sha256`, чьи байты уже лежат в кэше и совпадают, по-прежнему берётся из кэша.<!--ru-->
- `--sandbox` — оба режима сразу; несовместим с `--allow-exec`.<!--ru-->

```bash
nrg --check --sandbox -f README.src.md
nrg --env-allow 'CI,GITHUB_*' -f README.src.md
```

Maven plugin: `<sandbox>`, `<noEnv>`, `<envAllow>`, `<offline>`; GitHub Action: `sandbox: true`.<!--en-->
Maven-плагин: `<sandbox>`, `<noEnv>`, `<envAllow>`, `<offline>`; GitHub Action: `sandbox: true`.<!--ru-->

#### ${en:'Line endings', ru:'Перевод строк'}

`--line-ending=auto|lf|crlf` controls the line-ending convention of the<!--en-->
generated output. Default `auto` preserves the existing on-disk file's<!--en-->
convention (CRLF stays CRLF, LF stays LF) and falls back to the platform<!--en-->
default for first-time generation. Use `lf` or `crlf` to pin the output<!--en-->
unconditionally — useful for Windows contributors regenerating LF<!--en-->
repositories and vice versa.<!--en-->
`--line-ending=auto|lf|crlf` управляет переводом строк в сгенерированном<!--ru-->
выводе. По умолчанию `auto` сохраняет переводы строк уже лежащего на диске<!--ru-->
файла (CRLF останется CRLF, LF — LF), а при первой генерации берёт принятые<!--ru-->
в системе. Значения `lf` и `crlf` жёстко фиксируют формат —<!--ru-->
полезно, например, когда репозиторий с LF перегенерируют<!--ru-->
на Windows, и наоборот.<!--ru-->

```bash
nrg --line-ending lf -f README.src.md
nrg --line-ending crlf -f README.src.md
```

In `--check` mode, `auto` ignores differences from the on-disk file that are<!--en-->
only in line endings (regeneration would have kept the existing convention anyway), so<!--en-->
contributors on different operating systems do not trip CI. An explicit `lf` / `crlf` does<!--en-->
flag a mismatch: the user asked for that convention.<!--en-->
В режиме `--check` со значением `auto` различия с файлом на диске только<!--ru-->
в переводах строк не считаются ошибкой (повторная генерация и так<!--ru-->
сохранила бы прежний формат), поэтому контрибьюторы с разных<!--ru-->
ОС не валят CI. Явные `lf` / `crlf` о таком несовпадении сообщают:<!--ru-->
этот формат пользователь задал сам.<!--ru-->

#### ${en:'Header customisation', ru:'Настройка заголовка'}

By default every generated file opens with two HTML comment lines that name<!--en-->
the template it was generated from and ask not to hand-edit the output:<!--en-->
По умолчанию каждый сгенерированный файл начинается с двух строк HTML-<!--ru-->
комментария: они называют шаблон, из которого сгенерирован файл, и просят<!--ru-->
не редактировать его руками:<!--ru-->

```markdown
<\!-- This file was automatically generated by Nanolaba Readme Generator (NRG) from README.src.md -->
<\!-- Do not edit it by hand: change README.src.md and regenerate. See https://github.com/nanolaba/readme-generator -->
```

The template path is relative to the generated file (`../../README.src.md` for<!--en-->
`docs/ru/README.md`), so a reader or a coding agent that opens the output first<!--en-->
goes straight to the file to edit. The NRG version is not part of the default<!--en-->
header, so upgrading NRG does not change every generated file.<!--en-->
Путь к шаблону указан относительно сгенерированного файла (`../../README.src.md`<!--ru-->
для `docs/ru/README.md`): читатель — или ИИ-агент, — открывший сначала результат,<!--ru-->
сразу попадает в файл, который нужно править. Версии NRG в заголовке по умолчанию<!--ru-->
нет, поэтому обновление NRG не меняет все сгенерированные файлы.<!--ru-->

Two flags override the header: `--no-header` strips the comment entirely;<!--en-->
`--header-text "..."` replaces it with arbitrary text (use `\n` for line breaks,<!--en-->
also `\r`, `\t`, `\\`). The text may contain the placeholders `<source>` (the<!--en-->
template path, as above), `<lang>` (language code) and `<version>` (NRG version).<!--en-->
The two flags are mutually exclusive. The template properties<!--en-->
`<\!--\@nrg.noHeader=true-->` and `<\!--\@nrg.headerText=...-->` do the<!--en-->
same; the CLI flag wins when both are set.<!--en-->
Два флага переопределяют заголовок: `--no-header` полностью убирает<!--ru-->
комментарий, `--header-text "..."` заменяет его произвольным текстом<!--ru-->
(используйте `\n` для переноса строки, также `\r`, `\t`, `\\`). В тексте можно<!--ru-->
использовать плейсхолдеры `<source>` (путь к шаблону, как выше), `<lang>` (код<!--ru-->
языка) и `<version>` (версия NRG). Флаги взаимно исключающие. Свойства<!--ru-->
шаблона `<\!--\@nrg.noHeader=true-->` и `<\!--\@nrg.headerText=...-->`<!--ru-->
делают то же самое; если заданы оба, приоритет у CLI-флага.<!--ru-->

```bash
nrg --no-header -f README.src.md
nrg --header-text '<!-- Generated from <source> by NRG <version> -->\n<!-- See /wiki for editing rules -->' -f README.src.md
```

A property marker ends at the first `-->`, so a header that is itself an HTML<!--en-->
comment is written in the template with both ends escaped — <code>&lt;&#92;!--</code> and <code>--&#92;&gt;</code>:<!--en-->
Маркер свойства заканчивается на первом `-->`, поэтому заголовок в виде<!--ru-->
HTML-комментария записывается в шаблоне с экранированием обоих концов —<!--ru-->
<code>&lt;&#92;!--</code> и <code>--&#92;&gt;</code>:<!--ru-->

<code>&lt;!--@nrg.headerText=&lt;&#92;!-- Generated from &lt;source&gt;; edit the template, not this file --&#92;&gt;--&gt;</code>

#### ${en:'Multiple files and glob patterns', ru:'Несколько файлов и glob-паттерны'}

Pass several source files in one invocation, either as explicit positional<!--en-->
arguments or as `glob:`-style patterns:<!--en-->
В одну команду можно передать несколько исходных файлов — либо явным<!--ru-->
списком, либо glob-паттернами:<!--ru-->

```bash
nrg README.src.md docs/Guide.src.md
nrg "docs/**/*.src.md"
```

Glob expansion uses `java.nio.file.PathMatcher` with `glob:` syntax, so<!--en-->
behavior is identical on Windows, Linux, and macOS regardless of the shell.<!--en-->
Quote the pattern so the shell does not expand it first.<!--en-->
The `-f <file>` flag names exactly one file, without glob expansion, and<!--en-->
is mutually exclusive with positional arguments; passing both prints<!--en-->
an error and exits with status `64`.<!--en-->
Glob-паттерн раскрывается через `java.nio.file.PathMatcher`<!--ru-->
с синтаксисом `glob:` — поведение одинаково на Windows, Linux и macOS<!--ru-->
независимо от командной оболочки. Заключайте паттерн в кавычки, чтобы<!--ru-->
сначала его не раскрыл сам шелл. Флаг `-f <file>` задаёт ровно один файл, без<!--ru-->
раскрытия glob-паттернов, и несовместим с позиционными аргументами:<!--ru-->
если передать и то и другое, NRG выводит ошибку и завершается с кодом `64`.<!--ru-->

By default each input is processed independently: an error on one file<!--en-->
is logged but the rest still run, and the overall exit code is the most<!--en-->
severe one of all files (see [Exit codes](#exit-codes)). Pass `--fail-fast` to stop on the first non-zero result.<!--en-->
По умолчанию каждый файл обрабатывается независимо: ошибка на одном<!--ru-->
логируется, но NRG продолжает с остальными, а общий код возврата —<!--ru-->
самый серьёзный из кодов всех файлов (см. [«Коды возврата»](#коды-возврата)). Флаг `--fail-fast` останавливает<!--ru-->
обработку на первом ненулевом результате.<!--ru-->

```bash
nrg --fail-fast "docs/**/*.src.md"
```

A pattern that matches no files logs a warning. If the entire input set<!--en-->
matches nothing, the run exits with status `64` and the message<!--en-->
`No source files matched any of the supplied patterns`.<!--en-->
На паттерн без совпадений NRG выводит предупреждение. Если не нашлось<!--ru-->
ни одного файла, программа завершается с кодом `64` и сообщением<!--ru-->
`No source files matched any of the supplied patterns`.<!--ru-->

### ${en:'Use as maven plugin', ru:'Использование как плагина для maven'}

Добавьте следующий код в ваш `pom.xml`:<!--ru-->
Add the following code to your `pom.xml`:<!--en-->

```xml

<plugins>
    <plugin>
        <groupId>com.nanolaba</groupId>
        <artifactId>nrg-maven-plugin</artifactId>
        <version>${stableVersion}</version>
        <configuration>
            <file>
                <item>README.src.md</item>
                <item>another-file.src.md</item>
            </file>
            <logLevel>warn</logLevel>
            <widgets>
                <widget>com.example.MyWidget</widget>
                <widget>com.example.OtherWidget</widget>
            </widgets>
            <check>false</check>
            <failFast>false</failFast>
            <lineEnding>auto</lineEnding>
            <noHeader>false</noHeader>
        </configuration>
        <dependencies>
            <dependency>
                <groupId>com.example</groupId>
                <artifactId>my-widgets</artifactId>
                <version>1.0.0</version>
            </dependency>
        </dependencies>
        <executions>
            <execution>
                <phase>compile</phase>
                <goals>
                    <goal>create-files</goal>
                </goals>
            </execution>
        </executions>
    </plugin>
</plugins>
```

Each `<file>` entry can be a literal path or a glob pattern (same `glob:`<!--en-->
syntax as the CLI). Multi-doc projects can replace a long list with<!--en-->
`<file>**/*.src.md</file>` and let NRG expand it. Set<!--en-->
`<failFast>true</failFast>` (or `-DfailFast=true`) to abort on the first<!--en-->
non-zero result; with the default `false`, diagnostics are aggregated<!--en-->
across every matched file.<!--en-->
Каждый элемент `<file>` может быть как явным путём, так и glob-паттерном<!--ru-->
(тот же синтаксис `glob:`, что и в CLI). Многодокументные проекты могут<!--ru-->
заменить длинный список одним `<file>**/*.src.md</file>`, NRG раскроет<!--ru-->
паттерн сам. Параметр `<failFast>true</failFast>` (или `-DfailFast=true`)<!--ru-->
прерывает обработку на первом ненулевом результате; со значением по умолчанию<!--ru-->
`false` диагностики собираются по всем найденным файлам.<!--ru-->

`<noHeader>true</noHeader>` (or `-DnoHeader=true`) drops the auto-generated<!--en-->
two-line head comment from every output file; `<headerText>...</headerText>`<!--en-->
(or `-DheaderText="..."`) replaces it with arbitrary text. Use `\n` for<!--en-->
line breaks. The two parameters are mutually exclusive — passing both<!--en-->
fails the build with a CLI parse error.<!--en-->
`<noHeader>true</noHeader>` (или `-DnoHeader=true`) убирает автоматический<!--ru-->
двухстрочный комментарий-заголовок из каждого выходного файла;<!--ru-->
`<headerText>...</headerText>` (или `-DheaderText="..."`) заменяет его<!--ru-->
произвольным текстом. Используйте `\n` для перевода строк. Параметры<!--ru-->
взаимно исключающие: если задать оба, сборка падает с ошибкой<!--ru-->
разбора аргументов CLI.<!--ru-->

`-Dnrg.skip=true` turns the goal off for one run without editing the POM: it<!--en-->
logs `Skipping NRG` and does nothing else, so missing templates or an invalid<!--en-->
configuration do not fail the build either. To turn it off in a profile, set the<!--en-->
property there: `<nrg.skip>true</nrg.skip>` in `<properties>`. The matching<!--en-->
parameter is `<skip>`. Needs NRG 1.5 or newer.<!--en-->
`-Dnrg.skip=true` отключает цель на один запуск без правки POM: она пишет в лог<!--ru-->
`Skipping NRG` и больше ничего не делает, так что ни отсутствующие шаблоны, ни<!--ru-->
неверная конфигурация сборку тоже не уронят. Чтобы отключить её в профиле, задайте<!--ru-->
там свойство: `<nrg.skip>true</nrg.skip>` в `<properties>`. Соответствующий<!--ru-->
параметр — `<skip>`. Нужен NRG 1.5 или новее.<!--ru-->

Since NRG 1.5 the plugin follows Maven's own switches: with `mvn -q` it logs only<!--en-->
errors, with `mvn -X` debug messages as well. `<logLevel>` (or `-DlogLevel=...`)<!--en-->
and the environment variable `NRG_LOG_LEVEL` win over the switches, in this order.<!--en-->
Начиная с NRG 1.5 плагин учитывает ключи самого Maven: с `mvn -q` он пишет в лог только<!--ru-->
ошибки, а с `mvn -X` — ещё и отладочные сообщения. `<logLevel>` (или `-DlogLevel=...`)<!--ru-->
и переменная окружения `NRG_LOG_LEVEL` сильнее этих ключей, именно в таком порядке.<!--ru-->

> [!NOTE]<!--en-->
> **Multi-module (aggregator) projects:** the `create-files` goal is declared<!--en-->
> with `inheritByDefault = false`, so child modules of a `<packaging>pom</packaging>`<!--en-->
> aggregator do not re-run NRG in their own working directory by default<!--en-->
> (where `README.src.md` typically does not exist). Declare the plugin once in<!--en-->
> the parent POM and the goal runs only at the root. A child module that<!--en-->
> needs its own README opts in with<!--en-->
> `<inherited>true</inherited>` in its own POM.<!--en-->

> [!NOTE]<!--ru-->
> **Многомодульные (aggregator) проекты:** цель `create-files` объявлена с<!--ru-->
> `inheritByDefault = false`, поэтому дочерние модули агрегатора с<!--ru-->
> `<packaging>pom</packaging>` не перезапускают NRG в собственном каталоге<!--ru-->
> по умолчанию (где `README.src.md` обычно отсутствует). Объявите плагин один<!--ru-->
> раз в родительском POM, и цель отработает только в корне. Если дочернему<!--ru-->
> модулю всё же нужен свой README, включите цель через<!--ru-->
> `<inherited>true</inherited>` в его POM.<!--ru-->

The `<widgets>` entries must name public classes that implement `NRGWidget`<!--en-->
and declare a public no-argument constructor, and their artifact must be<!--en-->
listed under the plugin's own `<dependencies>` so Maven can resolve them.<!--en-->
On a name collision, POM-declared widgets override those declared via the<!--en-->
`nrg.widgets` template property.<!--en-->
Элементы `<widgets>` должны указывать на публичные классы, реализующие<!--ru-->
`NRGWidget` и имеющие публичный конструктор без аргументов; их артефакт<!--ru-->
нужно подключить через `<dependencies>` самого плагина, чтобы<!--ru-->
Maven мог их найти. При совпадении имён виджеты из POM имеют приоритет<!--ru-->
над объявленными через свойство шаблона `nrg.widgets`.<!--ru-->

Set `<check>true</check>` (or pass `-Dcheck=true` on the command line)<!--en-->
to run the plugin in verification mode: no files are written, and the<!--en-->
build fails with a `MojoExecutionException` and a diff in the log when<!--en-->
the generated output differs from the files on disk. Handy for a<!--en-->
`mvn verify` step in CI to guard against stale READMEs.<!--en-->
Параметр `<check>true</check>` (или `-Dcheck=true` из командной строки)<!--ru-->
переключает плагин в режим проверки: файлы не записываются, при<!--ru-->
расхождении сборка падает с `MojoExecutionException` и выводом diff<!--ru-->
в лог. Удобно для шага `mvn verify` в CI, чтобы не пропустить устаревший<!--ru-->
README.<!--ru-->

`<validate>true</validate>` (or `-Dvalidate=true`) scans<!--en-->
the templates for authoring mistakes (the checks listed in<!--en-->
[Validating source templates](#validating-source-templates)) without<!--en-->
generating any output. The build fails with a `MojoExecutionException`<!--en-->
when an error is reported; warnings are only logged. Mutually exclusive with `<check>`.<!--en-->
Параметр `<validate>true</validate>` (или `-Dvalidate=true`) сканирует<!--ru-->
шаблоны на типичные ошибки авторов (проверки перечислены в разделе<!--ru-->
[«Валидация исходных шаблонов»](#валидация-исходных-шаблонов)) без генерации<!--ru-->
файлов. Сборка падает с `MojoExecutionException`, если найдена ошибка;<!--ru-->
предупреждения только выводятся в лог. Несовместим с `<check>`.<!--ru-->

`<format>json</format>` (or `-Dformat=json`) passes `--format` through; see<!--en-->
[Machine-readable output](#machine-readable-output). The build fails on exit code `1`<!--en-->
(`<check>`), `2` and `64` with a message that names which of them it was.<!--en-->
`<format>json</format>` (или `-Dformat=json`) передаёт `--format` — см.<!--ru-->
[«Машиночитаемый вывод»](#машиночитаемый-вывод). Сборка падает на кодах `1`<!--ru-->
(`<check>`), `2` и `64`, и сообщение называет, какой из них вернулся.<!--ru-->

`<fileNamePattern>` and `<defaultLanguageFileNamePattern>` (or<!--en-->
`-DfileNamePattern=...` / `-DdefaultLanguageFileNamePattern=...`) mirror<!--en-->
the `--file-name-pattern` / `--default-language-file-name-pattern` CLI flags<!--en-->
and override `nrg.fileNamePattern` / `nrg.defaultLanguageFileNamePattern`<!--en-->
template properties when set.<!--en-->
Параметры `<fileNamePattern>` и `<defaultLanguageFileNamePattern>` (либо<!--ru-->
`-DfileNamePattern=...` / `-DdefaultLanguageFileNamePattern=...`) дублируют<!--ru-->
CLI-флаги `--file-name-pattern` / `--default-language-file-name-pattern` и<!--ru-->
переопределяют свойства шаблона `nrg.fileNamePattern` /<!--ru-->
`nrg.defaultLanguageFileNamePattern`, если заданы.<!--ru-->

Чтобы использовать SNAPSHOT-версии, добавьте в `pom.xml` ещё и этот код:<!--ru-->
To use SNAPSHOT versions, also add the following to your `pom.xml`:<!--en-->

```xml

<pluginRepositories>
    <pluginRepository>
        <id>central.sonatype.com-snapshot</id>
        <url>https://central.sonatype.com/repository/maven-snapshots</url>
        <releases>
            <enabled>false</enabled>
        </releases>
        <snapshots>
            <enabled>true</enabled>
            <updatePolicy>always</updatePolicy>
        </snapshots>
    </pluginRepository>
</pluginRepositories>
```

${widget:import(path='GitHubAction.src.md')}

### ${en:'Use as a java-library', ru:'Использование в качестве java-библиотеки'}

**Maven (pom.xml)**

```xml

<dependency>
    <groupId>com.nanolaba</groupId>
    <artifactId>readme-generator</artifactId>
    <version>${stableVersion}</version>
</dependency>  
```

**Gradle (build.gradle)**

```groovy
implementation 'com.nanolaba:readme-generator:${stableVersion}'
```

**${en:'Manual download', ru:'Скачивание вручную'}**

<!--@mavenCentral=https://repo1.maven.org/maven2/com/nanolaba/readme-generator/${stableVersion}-->
Get the JAR from [Maven Central](${mavenCentral}).<!--en-->
Add it to your project's classpath.<!--en-->
Скачайте JAR из [Maven Central](${mavenCentral})<!--ru-->
и добавьте его в classpath проекта.<!--ru-->

Then call NRG from your code with <!--en-->
the same arguments as on the command line, for example:<!--en-->
После этого NRG можно вызывать из своего кода <!--ru-->
с теми же аргументами, что и в командной строке, например:<!--ru-->

```java
int exitCode = NRG.run("-f", "path-to-file", "--charset", "UTF-8");
```

`NRG.run` returns the [exit code](#exit-codes). Don't call `NRG.main` from an application: like the command line, it ends the JVM with `System.exit` when the run fails.<!--en-->
`NRG.run` возвращает [код возврата](#коды-возврата). Не вызывайте из приложения `NRG.main`: как и командная строка, при неудаче он завершает JVM через `System.exit`.<!--ru-->

The `Generator` class gives more control <!--en-->
over the configuration:<!--en-->
Больше возможностей для настройки <!--ru-->
даёт класс `Generator`:<!--ru-->

```java
${widget:import(path='../nrg/src/test/java/com/nanolaba/nrg/examples/GeneratorExample.java')}
```
