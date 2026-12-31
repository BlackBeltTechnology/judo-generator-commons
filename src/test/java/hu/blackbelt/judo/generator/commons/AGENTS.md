# hu.blackbelt.judo.generator.commons (tests)

Per-file record (partial: rows added per change).

| File | Purpose |
|---|---|
| `BufferedSlf4jLoggerTest.java` | Pins Epsilon behaviour of `BufferedSlf4jLogger`: only enabled levels, call order, `String.format`, throwable carried, nothing before close, 2nd close no-op (TP-33). See change: yaml-pipeline-generators |
| `ChainedURLTemplateLoaderTest.java` | Pins override lookup: every load, partial in loop, original included in every notation, recursion, parallel threads, jar roots. See change: JNG-6533 |
| `CleanGeneratedTest.java` | Pins `cleanGeneratedFromChecksumInDirectory`: deletes unchanged files only, keeps changed, ignored and reset ones, cleans actor directories. See change: JNG-6535 |
| `GenerateFileTest.java` | Pins errors of `generateFile`: missing or empty copy source names template, source, target; no source needed when condition is false; failing condition and `templateContext` keep the cause. See change: JNG-6537. |
