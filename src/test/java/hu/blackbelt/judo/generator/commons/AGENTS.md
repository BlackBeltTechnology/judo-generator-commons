# hu.blackbelt.judo.generator.commons (tests)

Per-file record.

| File | Purpose |
|---|---|
| `BufferedSlf4jLoggerTest.java` | Pins Epsilon behaviour of `BufferedSlf4jLogger`: only enabled levels, call order, `String.format`, throwable carried, nothing before close, 2nd close no-op (TP-33). See change: yaml-pipeline-generators |
| `ChainedURLTemplateLoaderTest.java` | Pins override lookup: every load, partial in loop, original included in every notation, recursion, parallel threads, jar roots. See change: JNG-6533 |
| `ChecksumIgnoreTest.java` | `ChecksumIgnore.shouldExcludeFile` with `.generator-checksum-ignore` files at root and three nested levels: exact name, `**/*.php`, single `*` depth, `folder/**` (contents only, not the folder), patterns relative to their own directory. |
| `CleanGeneratedTest.java` | Pins `cleanGeneratedFromChecksumInDirectory`: deletes unchanged files only, keeps changed, ignored and reset ones, cleans actor directories. See change: JNG-6535 |
| `ContentComparatorTest.java` | `ContentComparator` with a `java` normalizer: spaces, tabs, imports and CRLF ignored, real differences found. `.txt` without normalizer compares exactly. Null and empty content. |
| `FileNormalizerRegistryTest.java` | `FileNormalizerRegistry`: extension lookup ignores case and leading dot, Windows paths, `extractExtension` (`.gitignore` gives `gitignore`, `Makefile` null), `fromConfigs` with explicit, preset, `auto`, mixed and null input. |
| `FileTypeNormalizerTest.java` | `FileTypeNormalizer.normalize`: each remove flag alone and combined, CRLF always to LF, flags default to false, patterns applied in listed order, null and empty input. |
| `GenerateFileTest.java` | Pins errors of `generateFile`: missing or empty copy source names template, source, target; no source needed when condition is false; failing condition and `templateContext` keep the cause. See change: JNG-6537. |
| `GeneratorIgnoreTest.java` | `GeneratorIgnore.shouldExcludeFile` with `.generator-ignore` files at root and three nested levels: exact name, `**/*.php`, single `*` depth, `folder/**` (contents only, not the folder), patterns relative to their own directory. |
| `ModelCacheTest.java` | `ModelCache`: loader runs every time without a scope and once inside one, identity matching, nested scopes with idempotent `close`, cached nulls, failed loader retried, loader reading other keys, 16 parallel threads computing a key once. |
| `ModelGeneratorRealWorldTest.java` | `ModelGenerator.writeDirectory` with realistic Java, TypeScript, YAML, JSON, XML, HTML and CSS content: regeneration, formatter changes accepted by presets, content changes rejected, separate `.generated-files-<actor>` index per actor, empty, large and Unicode files, special characters in paths. |
| `ModelGeneratorTest.java` | `ModelGenerator.writeDirectory` in temp dirs below `target`: index matches disk, manual edit throws `IllegalStateException`, `.generator-ignore` and `.generator-checksum-ignore`, stale file deletion, `recalculateChecksumToDirectory`, clean by index, `.gitignore` block created, appended and replaced. Checksum-ignore file kept until generated content changes, overwritten after build goals, reset checksum forces regeneration. |
| `NormalizedComparisonTest.java` | `ModelGenerator.writeDirectory` with a `FileNormalizerRegistry`: formatter-only edit keeps the file and its timestamp and stores the disk checksum in `.generated-files`; same edit without registry, a real edit, or a type without normalizer throws `IllegalStateException`. |
| `NormalizerPatternTest.java` | `NormalizerPattern.apply`: replacement, removal by default, `MULTILINE`, `DOTALL`, `CASE_INSENSITIVE`, null content and null pattern, cached compiled pattern, Java and TypeScript import regexes. |
| `NormalizerPresetsTest.java` | Every `NormalizerPresets` preset: extensions, flags and sample normalization, incl. ts/js quotes, trailing commas and semicolons. `auto`, `none`, name case, unknown name throws. Also pins `GeneratorModel` defaults of `normalizeContent` and `fileNormalizers`. |
