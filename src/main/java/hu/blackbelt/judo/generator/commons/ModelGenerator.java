package hu.blackbelt.judo.generator.commons;

/*-
 * #%L
 * JUDO Generator commons
 * %%
 * Copyright (C) 2018 - 2023 BlackBelt Technology
 * %%
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * This Source Code may also be made available under the following Secondary
 * Licenses when the conditions for such availability set forth in the Eclipse
 * Public License, v. 2.0 are satisfied: GNU General Public License, version 2
 * with the GNU Classpath Exception which is
 * available at https://www.gnu.org/software/classpath/license.html.
 *
 * SPDX-License-Identifier: EPL-2.0 OR GPL-2.0 WITH Classpath-exception-2.0
 * #L%
 */

import com.github.jknack.handlebars.Context;
import com.github.jknack.handlebars.ValueResolver;
import com.github.jknack.handlebars.io.URLTemplateLoader;
import com.google.common.base.Charsets;
import com.google.common.io.ByteStreams;
import java.io.*;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.Builder;
import lombok.Getter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.springframework.expression.spel.support.StandardEvaluationContext;

/**
 * This class loads descriptor yaml file and processing it.
 * The yaml file contains a entries describes the generation itself. On entry can
 * be used to generate several entries of files. @see {@link GeneratorTemplate}
 */
@Slf4j
public class ModelGenerator<M> {

    public static final String NEWLINE = System.getProperty("line.separator");

    public static final String GENERATED_FILES = ".generated-files";

    public static final String NAME = "name";
    public static final Boolean TEMPLATE_DEBUG =
        System.getProperty("templateDebug") != null;
    public static final String YAML = ".yaml";

    public static GeneratedFile generateFile(
        final ModelGeneratorContext generatorContext,
        final StandardEvaluationContext evaluationContext,
        final TemplateEvaulator templateEvaulator,
        final GeneratorTemplate generatorTemplate,
        final Context.Builder contextBuilder,
        final Logger log
    ) {
        GeneratedFile generatedFile = new GeneratedFile();
        boolean condition = true;
        if (templateEvaulator.getConditionExpression() != null) {
            try {
                condition = templateEvaulator
                    .getConditionExpression()
                    .getValue(evaluationContext, Boolean.class);
            } catch (Exception e) {
                throw new IllegalArgumentException(
                    "Could not evaluate condition expression in " +
                        generatorTemplate.toString(),
                    e
                );
            }
        }
        generatedFile.setCondition(condition);

        try {
            generatedFile.setPath(
                templateEvaulator
                    .getPathExpression()
                    .getValue(evaluationContext, String.class)
            );
        } catch (Exception e) {
            throw new IllegalArgumentException(
                "Could not evaluate path expression in " +
                    generatorTemplate.toString(),
                e
            );
        }

        if (generatorTemplate.isCopy()) {
            String location = generatorTemplate.getTemplateName();
            if (location.startsWith("/")) {
                location = location.substring(1);
            }
            location = generatorContext.getTemplateLoader().resolve(location);
            Exception cause = null;
            try {
                URL resource = generatorContext
                    .getUrlResolver()
                    .getResource(location);
                if (resource != null) {
                    try (InputStream source = resource.openStream()) {
                        generatedFile.setContent(ByteStreams.toByteArray(source));
                    }
                }
            } catch (Exception e) {
                cause = e;
            }
            if (generatedFile.getContent() == null) {
                String message =
                    "Could not copy " + location + " to " + generatedFile.getPath() +
                    ", the file is missing or empty in " + generatorTemplate;
                // a file whose condition is false is not written, so it needs no source
                if (condition) {
                    throw new IllegalArgumentException(message, cause);
                }
                log.debug(message);
            }
        } else {
            StringWriter sourceFile = new StringWriter();
            try {
                Context context = contextBuilder.build();
                callBindContextForTypeIfCan(
                    generatorContext,
                    Context.class,
                    context
                );
                templateEvaulator.getTemplate().apply(context, sourceFile);
            } catch (Exception e) {
                throw new RuntimeException(
                    "Could not generate file: " + generatedFile.getPath(),
                    e
                );
            }
            generatedFile.setContent(
                sourceFile.toString().getBytes(Charsets.UTF_8)
            );
        }

        String permissions = null;
        if (generatorTemplate.getPermission() != null) {
            permissions = generatorTemplate.getPermission();
        } else if (
            generatorContext.getGeneratorModel().getPermission() != null
        ) {
            permissions = generatorContext.getGeneratorModel().getPermission();
        }
        if (permissions != null) {
            try {
                Set<PosixFilePermission> posixFilePermissions =
                    PosixFilePermissions.fromString(permissions);
                generatedFile.setPermissions(posixFilePermissions);
            } catch (IllegalArgumentException e) {
                throw new RuntimeException(
                    "Illegal permission for: " +
                        generatedFile.getPath() +
                        " Permission: " +
                        permissions
                );
            }
        }

        return generatedFile;
    }

    public static <D> Consumer<
        Map.Entry<D, Collection<GeneratedFile>>
    > getDirectoryWriterForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver,
        boolean validateChecksum,
        Logger log
    ) {
        return e ->
            writeDirectory(
                e.getValue(),
                actorTypeTargetDirectoryResolver.apply(e.getKey()),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e.getKey()),
                validateChecksum,
                null
            );
    }

    public static <D> Consumer<
        Map.Entry<D, Collection<GeneratedFile>>
    > getDirectoryWriterForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver,
        boolean validateChecksum,
        Logger log,
        FileNormalizerRegistry normalizerRegistry
    ) {
        return e ->
            writeDirectory(
                e.getValue(),
                actorTypeTargetDirectoryResolver.apply(e.getKey()),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e.getKey()),
                validateChecksum,
                normalizerRegistry
            );
    }

    public static Consumer<Collection<GeneratedFile>> getDirectoryWriter(
        Supplier<File> targetDirectoryResolver,
        boolean validateChecksum,
        Logger log
    ) {
        return e ->
            writeDirectory(
                e,
                targetDirectoryResolver.get(),
                GENERATED_FILES,
                validateChecksum,
                null
            );
    }

    public static Consumer<Collection<GeneratedFile>> getDirectoryWriter(
        Supplier<File> targetDirectoryResolver,
        boolean validateChecksum,
        Logger log,
        FileNormalizerRegistry normalizerRegistry
    ) {
        return e ->
            writeDirectory(
                e,
                targetDirectoryResolver.get(),
                GENERATED_FILES,
                validateChecksum,
                normalizerRegistry
            );
    }

    public static void writeDirectory(
        Collection<GeneratedFile> generatedFiles,
        File targetDirectory,
        String generatorFilesName,
        boolean validateChecksum
    ) {
        writeDirectory(
            generatedFiles,
            targetDirectory,
            generatorFilesName,
            validateChecksum,
            null
        );
    }

    public static void writeDirectory(
        Collection<GeneratedFile> generatedFiles,
        File targetDirectory,
        String generatorFilesName,
        boolean validateChecksum,
        FileNormalizerRegistry normalizerRegistry
    ) {
        Collection<GeneratedFile> generatedFilesFilteredWithCondition =
            generatedFiles
                .stream()
                .filter(f -> f.isCondition())
                .collect(Collectors.toList());

        GeneratorIgnore generatorIgnore = new GeneratorIgnore(
            targetDirectory.toPath()
        );
        ChecksumIgnore checksumIgnore = new ChecksumIgnore(
            targetDirectory.toPath()
        );

        Collection<GeneratorFileEntry> generatorFileEntryCollection =
            getGeneratorFiles(generatedFilesFilteredWithCondition);
        Collection<GeneratorFileEntry> savedFileEntryCollection =
            readGeneratedFiles(targetDirectory, generatorFilesName);
        Collection<GeneratorFileEntry> filesystemFileEntryCollection =
            readFilesystemEntries(targetDirectory, savedFileEntryCollection);

        Map<String, GeneratorFileEntry> generatorFileEntryMap =
            generatorFileEntryCollection
                .stream()
                .collect(
                    Collectors.toMap(
                        GeneratorFileEntry::getPath,
                        v -> v,
                        (a1, a2) -> a1
                    )
                );
        Map<String, GeneratorFileEntry> savedFileEntryMap =
            savedFileEntryCollection
                .stream()
                .collect(
                    Collectors.toMap(
                        GeneratorFileEntry::getPath,
                        v -> v,
                        (a1, a2) -> a1
                    )
                );
        Map<String, GeneratorFileEntry> filesystemFileEntryMap =
            filesystemFileEntryCollection
                .stream()
                .collect(
                    Collectors.toMap(
                        GeneratorFileEntry::getPath,
                        v -> v,
                        (a1, a2) -> a1
                    )
                );

        // Delete files which exist on filesystem (from previous generation) but are not in the newly generated output.
        // Files in .generator-ignore are protected from deletion.
        filesystemFileEntryCollection
            .parallelStream()
            .filter(f -> !generatorFileEntryMap.containsKey(f.getPath()))
            .filter(f -> {
                Path filePath = new File(targetDirectory, f.getPath()).toPath();
                boolean isIgnored = generatorIgnore.shouldExcludeFile(filePath);
                if (isIgnored) {
                    log.debug("File '{}' is in .generator-ignore, skipping deletion", f.getPath());
                }
                return !isIgnored;
            })
            .forEach(f -> {
                File fileToDelete = new File(targetDirectory, f.getPath());
                log.info("Deleting stale generated file: {}", f.getPath());
                if (!fileToDelete.delete()) {
                    log.warn("Failed to delete file: {}", fileToDelete.getAbsolutePath());
                }
            });

        // Build content map for normalized comparison (if normalizer registry is provided)
        ContentComparator contentComparator = normalizerRegistry != null &&
            normalizerRegistry.hasNormalizers()
            ? new ContentComparator(normalizerRegistry)
            : null;
        Map<String, byte[]> generatedContentMap = contentComparator != null
            ? generatedFilesFilteredWithCondition
                  .stream()
                  .collect(
                      Collectors.toMap(
                          GeneratedFile::getPath,
                          GeneratedFile::getContent,
                          (a1, a2) -> a1
                      )
                  )
            : Collections.emptyMap();

        // Track files that passed normalized comparison (to update their checksums)
        Set<String> normalizedMatchFiles = new HashSet<>();

        if (validateChecksum) {
            // Check files where filesystem checksum does not match with the last generated ones and it's not ignored.
            List<GeneratorFileEntry> checksumMismatchInFilesystem =
                filesystemFileEntryCollection
                    .stream()
                    .filter(f -> savedFileEntryMap.containsKey(f.getPath()))
                    .filter(f ->
                        !checksumIgnore.shouldExcludeFile(
                            new File(targetDirectory, f.getPath()).toPath()
                        )
                    )
                    .filter(f -> {
                        String saved = savedFileEntryMap
                            .get(f.getPath())
                            .getChecksum();
                        // Empty after resetChecksum: the file is generated again.
                        return (
                            !"".equals(saved) && !saved.equals(f.getChecksum())
                        );
                    })
                    .filter(f ->
                        !generatorIgnore.shouldExcludeFile(
                            new File(targetDirectory, f.getPath()).toPath()
                        )
                    )
                    .collect(Collectors.toList());

            // Apply normalized comparison fallback for files with checksum mismatch
            if (
                contentComparator != null &&
                checksumMismatchInFilesystem.size() > 0
            ) {
                List<GeneratorFileEntry> stillMismatched = new ArrayList<>();
                for (GeneratorFileEntry entry : checksumMismatchInFilesystem) {
                    if (
                        contentComparator.hasNormalizer(entry.getPath()) &&
                        generatedContentMap.containsKey(entry.getPath())
                    ) {
                        // Read filesystem file content
                        File file = new File(targetDirectory, entry.getPath());
                        try {
                            byte[] filesystemContent = Files.readAllBytes(
                                file.toPath()
                            );
                            byte[] generatedContent = generatedContentMap.get(
                                entry.getPath()
                            );

                            if (
                                contentComparator.compareNormalized(
                                    entry.getPath(),
                                    filesystemContent,
                                    generatedContent
                                )
                            ) {
                                // Normalized content matches - keep existing file, update checksum
                                normalizedMatchFiles.add(entry.getPath());
                                log.info(
                                    "File '{}' has equivalent normalized content, updating checksum",
                                    entry.getPath()
                                );
                            } else {
                                stillMismatched.add(entry);
                            }
                        } catch (IOException e) {
                            // If we can't read the file, treat it as a mismatch
                            stillMismatched.add(entry);
                        }
                    } else {
                        stillMismatched.add(entry);
                    }
                }
                checksumMismatchInFilesystem = stillMismatched;
            }

            if (checksumMismatchInFilesystem.size() > 0) {
                throw new IllegalStateException(
                    "There are manual changes in the generated files.\n" +
                        "Please discard the changes, delete file or put them to .generator-ignore:\n\t" +
                        String.join(
                            "\n\t",
                            checksumMismatchInFilesystem
                                .stream()
                                .map(f -> f.getPath())
                                .collect(Collectors.toList())
                        )
                );
            }
        }

        // Check files where generated checksum does not match with the last generated ones.
        Map<String, GeneratorFileEntry> haveToGenerate =
            generatorFileEntryCollection
                .stream()
                .filter(
                    f ->
                        !filesystemFileEntryMap.containsKey(f.getPath()) ||
                        !savedFileEntryMap.containsKey(f.getPath()) ||
                        !(savedFileEntryMap.containsKey(f.getPath()) &&
                            savedFileEntryMap
                                .get(f.getPath())
                                .getChecksum()
                                .equals(f.getChecksum()))
                )
                .filter(f ->
                    !generatorIgnore.shouldExcludeFile(
                        new File(targetDirectory, f.getPath()).toPath()
                    )
                )
                .collect(
                    Collectors.toMap(
                        GeneratorFileEntry::getPath,
                        v -> v,
                        (a1, a2) -> a1
                    )
                );

        // After resetChecksum manual changes cannot be recognised, so at least tell which files lose their content
        List<String> overwrittenAfterReset = haveToGenerate
            .values()
            .stream()
            .filter(f ->
                filesystemFileEntryMap.containsKey(f.getPath()) &&
                savedFileEntryMap.containsKey(f.getPath()) &&
                "".equals(savedFileEntryMap.get(f.getPath()).getChecksum()) &&
                !f
                    .getChecksum()
                    .equals(
                        filesystemFileEntryMap.get(f.getPath()).getChecksum()
                    )
            )
            .map(GeneratorFileEntry::getPath)
            .sorted()
            .collect(Collectors.toList());
        if (!overwrittenAfterReset.isEmpty()) {
            log.warn(
                "Checksums were reset, {} file(s) in {} differ from the generated content and are written again. Formatting and manual changes in them are lost:\n\t{}",
                overwrittenAfterReset.size(),
                targetDirectory,
                String.join("\n\t", overwrittenAfterReset)
            );
        }

        // Exclude files that passed normalized comparison from generation
        generatedFilesFilteredWithCondition
            .parallelStream()
            .filter(f -> haveToGenerate.containsKey(f.getPath()))
            .filter(f -> !normalizedMatchFiles.contains(f.getPath()))
            .forEach(f -> writeFile(targetDirectory, generatorIgnore, f));

        // Update checksums for files that passed normalized comparison
        // (use the filesystem checksum so it matches the actual file on disk)
        Collection<GeneratorFileEntry> finalFileEntryCollection;
        if (!normalizedMatchFiles.isEmpty()) {
            finalFileEntryCollection = generatorFileEntryCollection
                .stream()
                .map(entry -> {
                    if (normalizedMatchFiles.contains(entry.getPath())) {
                        // Use filesystem checksum for files that passed normalized comparison
                        GeneratorFileEntry filesystemEntry =
                            filesystemFileEntryMap.get(entry.getPath());
                        if (filesystemEntry != null) {
                            return GeneratorFileEntry.generatorFileEntry()
                                .path(entry.getPath())
                                .checksum(filesystemEntry.getChecksum())
                                .build();
                        }
                    }
                    return entry;
                })
                .collect(Collectors.toList());
        } else {
            finalFileEntryCollection = generatorFileEntryCollection;
        }

        writeGeneratedFiles(
            targetDirectory,
            finalFileEntryCollection,
            generatorFilesName
        );
    }

    public static <D> Consumer<D> getDirectoryChecksumRemoverForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver
    ) {
        return e ->
            resetGeneratedFilesChecksum(
                actorTypeTargetDirectoryResolver.apply(e),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e)
            );
    }

    public static Runnable getDirectoryChecksumRemover(
        Supplier<File> targetDirectoryResolver
    ) {
        return () ->
            resetGeneratedFilesChecksum(
                targetDirectoryResolver.get(),
                GENERATED_FILES
            );
    }

    public static <D> Consumer<D> getDirectoryCleanerForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver
    ) {
        return e ->
            cleanGeneratedFromChecksumInDirectory(
                actorTypeTargetDirectoryResolver.apply(e),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e)
            );
    }

    public static Runnable getDirectoryCleaner(
        Supplier<File> targetDirectoryResolver
    ) {
        return () ->
            cleanGeneratedFromChecksumInDirectory(
                targetDirectoryResolver.get(),
                GENERATED_FILES
            );
    }

    public static <D> Consumer<D> getDirectoryGitignoreSynchronizerForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver,
        Function<String, Boolean> fileIsIgnored
    ) {
        return e ->
            synchronizeGeneratorIgnoredFileWithGitignoreInDirectory(
                actorTypeTargetDirectoryResolver.apply(e),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e),
                fileIsIgnored
            );
    }

    public static Runnable getDirectoryGitignoreSynchronizer(
        Supplier<File> targetDirectoryResolver,
        Function<String, Boolean> fileIsIgnored
    ) {
        return () ->
            synchronizeGeneratorIgnoredFileWithGitignoreInDirectory(
                targetDirectoryResolver.get(),
                GENERATED_FILES,
                fileIsIgnored
            );
    }

    public static <D> Consumer<D> getDirectoryChecksumCalculatorForActor(
        Function<D, File> actorTypeTargetDirectoryResolver,
        Function<D, String> actorTypeNameResolver
    ) {
        return e ->
            recalculateChecksumToDirectory(
                actorTypeTargetDirectoryResolver.apply(e),
                GENERATED_FILES + "-" + actorTypeNameResolver.apply(e)
            );
    }

    public static Runnable getDirectoryChecksumCalculator(
        Supplier<File> targetDirectoryResolver
    ) {
        return () ->
            recalculateChecksumToDirectory(
                targetDirectoryResolver.get(),
                GENERATED_FILES
            );
    }

    public static void recalculateChecksumToDirectory(
        File targetDirectory,
        String generatorFilesName
    ) {
        Collection<GeneratorFileEntry> savedFileEntryCollection =
            readGeneratedFiles(targetDirectory, generatorFilesName);
        Collection<GeneratorFileEntry> filesystemFileEntryCollection =
            readFilesystemEntries(targetDirectory, savedFileEntryCollection);
        writeGeneratedFiles(
            targetDirectory,
            filesystemFileEntryCollection,
            generatorFilesName
        );
    }

    /**
     * Deletes the generated files which are unchanged since the generation. Changed files and files in
     * <code>.generator-ignore</code> are kept, together with their entries in the index. After a checksum reset it is
     * not known whether a file was changed, so these files are kept too.
     */
    public static void cleanGeneratedFromChecksumInDirectory(
        File targetDirectory,
        String generatorFilesName
    ) {
        Collection<GeneratorFileEntry> savedFileEntryCollection =
            readGeneratedFiles(targetDirectory, generatorFilesName);
        if (savedFileEntryCollection.isEmpty()) {
            return;
        }

        GeneratorIgnore generatorIgnore = new GeneratorIgnore(
            targetDirectory.toPath()
        );
        List<GeneratorFileEntry> kept = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (GeneratorFileEntry entry : savedFileEntryCollection) {
            File file = new File(targetDirectory, entry.getPath());
            if (!file.exists()) {
                continue;
            }
            if (generatorIgnore.shouldExcludeFile(file.toPath())) {
                log.debug("File '{}' is in .generator-ignore, skipping clean deletion", entry.getPath());
                kept.add(entry);
            } else if (!ChecksumUtil.getMD5(file.toPath()).equals(entry.getChecksum())) {
                changed.add(entry.getPath());
                kept.add(entry);
            } else {
                log.debug("Cleaning generated file: {}", entry.getPath());
                if (!file.delete()) {
                    log.warn("Failed to delete file: {}", file.getAbsolutePath());
                    kept.add(entry);
                }
            }
        }

        if (!changed.isEmpty()) {
            log.warn(
                "{} generated file(s) in {} are kept, because they were changed or their checksum was reset:\n\t{}",
                changed.size(),
                targetDirectory.getAbsolutePath(),
                String.join("\n\t", changed)
            );
        }
        // An empty index means the same as no index
        writeGeneratedFiles(targetDirectory, kept, generatorFilesName);
    }

    public static void synchronizeGeneratorIgnoredFileWithGitignoreInDirectory(
        File targetDirectory,
        String generatorFilesName,
        Function<String, Boolean> fileIsIgnored
    ) {
        GitIgnoreSynchronizer gitIgnoreSynchronizer = new GitIgnoreSynchronizer(
            targetDirectory.toPath()
        );
        gitIgnoreSynchronizer.addGeneratedFiles(
            readGeneratedFiles(targetDirectory, generatorFilesName)
                .stream()
                .filter(e -> !fileIsIgnored.apply(e.getPath()))
                .toList()
        );
    }

    public static List<GeneratorFileEntry> getGeneratorFiles(
        Collection<GeneratedFile> generatedFiles
    ) {
        ArrayList<GeneratorFileEntry> result = new ArrayList();
        result.addAll(
            generatedFiles
                .stream()
                .map(f ->
                    GeneratorFileEntry.generatorFileEntry()
                        .path(f.getPath())
                        .checksum(ChecksumUtil.getMD5(f.getContent()))
                        .build()
                )
                .collect(Collectors.toList())
        );

        Collections.sort(result);
        return result;
    }

    private static void writeFile(
        File targetDirectory,
        GeneratorIgnore generatorIgnore,
        GeneratedFile generatedFile
    ) {
        File outFile = new File(targetDirectory, generatedFile.getPath());
        outFile.getParentFile().mkdirs();

        try {
            if (outFile.exists()) {
                log.debug(
                    "File already exists, overwrite: " +
                        outFile.getAbsolutePath()
                );
                outFile.delete();
            }
            ByteStreams.copy(
                new ByteArrayInputStream(generatedFile.getContent()),
                new FileOutputStream(outFile)
            );
            if (generatedFile.getPermissions() != null) {
                if (
                    FileSystems.getDefault()
                        .supportedFileAttributeViews()
                        .contains("posix")
                ) {
                    Files.setPosixFilePermissions(
                        outFile.toPath(),
                        generatedFile.getPermissions()
                    );
                } else {
                    if (
                        generatedFile
                            .getPermissions()
                            .contains(PosixFilePermission.OWNER_EXECUTE)
                    ) {
                        outFile.setExecutable(
                            true,
                            !(generatedFile
                                    .getPermissions()
                                    .contains(
                                        PosixFilePermission.GROUP_EXECUTE
                                    ) ||
                                generatedFile
                                    .getPermissions()
                                    .contains(
                                        PosixFilePermission.OTHERS_EXECUTE
                                    ))
                        );
                    }
                    if (
                        generatedFile
                            .getPermissions()
                            .contains(PosixFilePermission.OWNER_READ)
                    ) {
                        outFile.setReadable(
                            true,
                            !(generatedFile
                                    .getPermissions()
                                    .contains(PosixFilePermission.GROUP_READ) ||
                                generatedFile
                                    .getPermissions()
                                    .contains(PosixFilePermission.OTHERS_READ))
                        );
                    }
                    if (
                        generatedFile
                            .getPermissions()
                            .contains(PosixFilePermission.OWNER_WRITE)
                    ) {
                        outFile.setReadable(
                            true,
                            !(generatedFile
                                    .getPermissions()
                                    .contains(
                                        PosixFilePermission.GROUP_WRITE
                                    ) ||
                                generatedFile
                                    .getPermissions()
                                    .contains(PosixFilePermission.OTHERS_WRITE))
                        );
                    }
                }
            }
        } catch (Exception exception) {
            log.error("Could not write file: " + outFile.getAbsolutePath());
            throw new RuntimeException(exception);
        }
    }

    public static void resetGeneratedFilesChecksum(
        File targetDirectory,
        String generatedFileName
    ) {
        Collection<GeneratorFileEntry> savedFileEntryCollection =
            readGeneratedFiles(targetDirectory, generatedFileName);
        savedFileEntryCollection.forEach(s -> {
            s.setChecksum("");
        });
        writeGeneratedFiles(
            targetDirectory,
            savedFileEntryCollection,
            generatedFileName
        );
    }

    public static void writeGeneratedFiles(
        File targetDirectory,
        Collection<GeneratorFileEntry> generatorFileEntryCollection,
        String generatedFileName
    ) {
        try {
            targetDirectory.mkdirs();
            List<GeneratorFileEntry> generatorFileEntryList = new ArrayList<>(
                generatorFileEntryCollection
            );
            Collections.sort(
                generatorFileEntryList,
                Comparator.comparing(GeneratorFileEntry::getPath)
            );
            Files.write(
                Paths.get(targetDirectory.getAbsolutePath(), generatedFileName),
                String.join(
                    NEWLINE,
                    generatorFileEntryList
                        .stream()
                        .map(f -> f.toString())
                        .collect(Collectors.toList())
                ).getBytes(StandardCharsets.UTF_8)
            );
        } catch (IOException e) {
            throw new RuntimeException(
                "Could not write file: " +
                    Paths.get(
                        targetDirectory.getAbsolutePath(),
                        generatedFileName
                    )
                        .toFile()
                        .getAbsolutePath(),
                e
            );
        }
    }

    public static Collection<GeneratorFileEntry> readFilesystemEntries(
        File targetDirectory,
        Collection<GeneratorFileEntry> generatorFileEntryCollection
    ) {
        return generatorFileEntryCollection
            .parallelStream()
            .map(f -> {
                File file = new File(targetDirectory, f.getPath());
                if (file.exists()) {
                    GeneratorFileEntry currentFileEntry =
                        GeneratorFileEntry.generatorFileEntry()
                            .checksum(ChecksumUtil.getMD5(file.toPath()))
                            .path(f.getPath())
                            .build();
                    return currentFileEntry;
                }
                return null;
            })
            .filter(f -> f != null)
            .collect(Collectors.toList());
    }

    public static Collection<GeneratorFileEntry> readGeneratedFiles(
        File targetDirectory,
        String generatedFileName
    ) {
        try {
            if (
                Paths.get(targetDirectory.getAbsolutePath(), generatedFileName)
                    .toFile()
                    .exists()
            ) {
                List<String> files = Files.readAllLines(
                    Paths.get(
                        targetDirectory.getAbsolutePath(),
                        generatedFileName
                    ),
                    StandardCharsets.UTF_8
                );
                List<GeneratorFileEntry> entries = files
                    .stream()
                    .map(s -> GeneratorFileEntry.fromString(s))
                    .collect(Collectors.toList());
                return entries;
            } else {
                return Collections.emptyList();
            }
        } catch (IOException e) {
            throw new RuntimeException(
                "Could not read file: " +
                    Paths.get(
                        targetDirectory.getAbsolutePath(),
                        generatedFileName
                    )
                        .toFile()
                        .getAbsolutePath(),
                e
            );
        }
    }

    public static void generateToDirectory(
        GeneratorParameter.GeneratorParameterBuilder builder
    ) throws Exception {
        generateToDirectory(builder.build());
    }

    public static <T> void generateToDirectory(GeneratorParameter<T> parameter)
        throws Exception {
        final AtomicBoolean loggerToBeClosed = new AtomicBoolean(false);
        Logger log = Objects.requireNonNullElseGet(parameter.log, () -> {
            loggerToBeClosed.set(true);
            return ModelGenerator.log;
        });

        try {
            GeneratorResult<T> result = parameter.performExecutor.apply(
                parameter
            );

            FileNormalizerRegistry effectiveRegistry = parameter.getEffectiveNormalizerRegistry();

            result.generatedByDiscriminator
                .entrySet()
                .stream()
                .filter(e ->
                    parameter.getDiscriminatorPredicate().test(e.getKey())
                )
                .forEach(
                    getDirectoryWriterForActor(
                        parameter.getDiscriminatorTargetDirectoryResolver(),
                        parameter.getDiscriminatorTargetNameResolver(),
                        parameter.isValidateChecksum(),
                        log,
                        effectiveRegistry
                    )
                );
            getDirectoryWriter(
                parameter.targetDirectoryResolver,
                parameter.isValidateChecksum(),
                log,
                effectiveRegistry
            ).accept(result.generated);
        } finally {
            if (loggerToBeClosed.get()) {
                try {
                    if (log instanceof Closeable) {
                        ((Closeable) log).close();
                    }
                } catch (Exception e) {
                    //noinspection ThrowFromFinallyBlock
                    throw new RuntimeException(e);
                }
            }
        }
    }

    public static void resetChecksums(
        GeneratorParameter.GeneratorParameterBuilder builder
    ) throws Exception {
        resetChecksums(builder.build());
    }

    public static void resetChecksums(GeneratorParameter parameter)
        throws Exception {
        getDirectoryChecksumRemover(parameter.targetDirectoryResolver);

        getDirectoryChecksumRemoverForActor(
            parameter.getDiscriminatorTargetDirectoryResolver(),
            parameter.getDiscriminatorTargetNameResolver()
        );
    }

    public static <T> void resetChecksumsInDirectory(
        GeneratorParameter<T> parameter,
        Collection<T> discriminators
    ) throws Exception {
        discriminators.forEach(
            getDirectoryChecksumRemoverForActor(
                parameter.getDiscriminatorTargetDirectoryResolver(),
                parameter.getDiscriminatorTargetNameResolver()
            )
        );
        getDirectoryChecksumRemover(parameter.targetDirectoryResolver).run();
    }

    /**
     * Cleans the common target directory only. For the directories of actors use
     * {@link #cleanGeneratedFromChecksumInDirectory(GeneratorParameter, Collection)}.
     */
    public static void cleanGeneratedFromChecksum(
        GeneratorParameter.GeneratorParameterBuilder builder
    ) throws Exception {
        cleanGeneratedFromChecksum(builder.build());
    }

    public static void cleanGeneratedFromChecksum(GeneratorParameter parameter)
        throws Exception {
        getDirectoryCleaner(parameter.targetDirectoryResolver).run();
    }

    public static <T> void cleanGeneratedFromChecksumInDirectory(
        GeneratorParameter<T> parameter,
        Collection<T> discriminators
    ) throws Exception {
        discriminators.forEach(
            getDirectoryCleanerForActor(
                parameter.getDiscriminatorTargetDirectoryResolver(),
                parameter.getDiscriminatorTargetNameResolver()
            )
        );
        getDirectoryCleaner(parameter.targetDirectoryResolver).run();
    }

    public static void synchronizeGitignore(
        GeneratorParameter.GeneratorParameterBuilder builder
    ) throws Exception {
        synchronizeGitignore(builder.build());
    }

    public static void synchronizeGitignore(GeneratorParameter parameter)
        throws Exception {
        getDirectoryChecksumRemover(parameter.targetDirectoryResolver);

        getDirectoryChecksumRemoverForActor(
            parameter.getDiscriminatorTargetDirectoryResolver(),
            parameter.getDiscriminatorTargetNameResolver()
        );
    }

    public static <T> void synchronizeGitignoreInDirectory(
        GeneratorParameter<T> parameter,
        Collection<T> discriminators,
        Function<String, Boolean> fileIsIgnored
    ) throws Exception {
        discriminators.forEach(
            getDirectoryGitignoreSynchronizerForActor(
                parameter.getDiscriminatorTargetDirectoryResolver(),
                parameter.getDiscriminatorTargetNameResolver(),
                fileIsIgnored
            )
        );
        getDirectoryGitignoreSynchronizer(
            parameter.targetDirectoryResolver,
            fileIsIgnored
        ).run();
    }

    public static <T> void recalculateChecksumToDirectory(
        GeneratorParameter<T> parameter,
        Collection<T> discriminators
    ) {
        discriminators.forEach(
            getDirectoryChecksumCalculatorForActor(
                parameter.getDiscriminatorTargetDirectoryResolver(),
                parameter.getDiscriminatorTargetNameResolver()
            )
        );
        getDirectoryChecksumCalculator(parameter.targetDirectoryResolver).run();
    }

    @SneakyThrows(IOException.class)
    public static InputStream getGeneratedFilesAsZip(
        Collection<GeneratedFile> generatedFiles
    ) {
        ByteArrayOutputStream generatedZip = new ByteArrayOutputStream();
        ZipOutputStream zipOutputStream = new ZipOutputStream(generatedZip);
        for (GeneratedFile generatedFile : generatedFiles) {
            zipOutputStream.putNextEntry(new ZipEntry(generatedFile.getPath()));
            zipOutputStream.write(
                generatedFile.getContent(),
                0,
                generatedFile.getContent().length
            );
            zipOutputStream.flush();
            zipOutputStream.closeEntry();
        }
        zipOutputStream.flush();
        zipOutputStream.close();
        return new ByteArrayInputStream(generatedZip.toByteArray());
    }

    @Builder
    @Getter
    public static final class CreateGeneratorContextArgument {

        String descriptorName;

        @Builder.Default
        LinkedHashMap<String, URI> uris = new LinkedHashMap<>();

        @Builder.Default
        Collection<Class> helpers = new ArrayList<>();

        @Builder.Default
        Class contextAccessor = null;

        @Builder.Default
        Function<Collection<URI>, URLTemplateLoader> urlTemplateLoaderFactory =
            null;

        @Builder.Default
        Function<Collection<URI>, URLResolver> urlResolverFactory = null;

        @Builder.Default
        Supplier<Class<?>> generatorModelMixin = null;

        @Builder.Default
        Supplier<Class<?>> generatorTemplateMixin = null;
    }

    public static ModelGeneratorContext createGeneratorContext(
        CreateGeneratorContextArgument args
    ) throws IOException {
        URLTemplateLoader urlTemplateLoader = null;
        URLResolver urlResolver = null;

        if (args.urlTemplateLoaderFactory != null) {
            urlTemplateLoader = args.urlTemplateLoaderFactory.apply(
                args.uris.values()
            );
            if (args.urlResolverFactory != null) {
                urlResolver = args.urlResolverFactory.apply(args.uris.values());
            } else {
                throw new IllegalStateException(
                    "Could not determinate URLResolver"
                );
            }
        } else {
            urlTemplateLoader = ChainedURLTemplateLoader.createFromURIs(
                args.uris.values()
            );
            if (args.urlResolverFactory != null) {
                urlResolver = args.urlResolverFactory.apply(args.uris.values());
            } else {
                urlResolver = (URLResolver) urlTemplateLoader;
            }
        }

        if (args.uris.isEmpty()) {
            throw new IllegalArgumentException(
                "Minimum one URI is mandatory for templates"
            );
        }

        GeneratorModel generatorModel = null;

        Map.Entry<String, URI> root = args.uris
            .entrySet()
            .stream()
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("No template URI is defined")
            );

        for (Map.Entry<String, URI> entry : args.uris.entrySet()) {
            GeneratorModel model = GeneratorModel.loadYamlURL(
                entry.getKey(),
                UriHelper.calculateRelativeURI(
                    entry.getValue(),
                    args.descriptorName + YAML
                )
                    .normalize()
                    .toURL(),
                args
            );
            if (entry == root || generatorModel == null) {
                generatorModel = model;
            } else {
                if (model != null && generatorModel != null) {
                    generatorModel.overrideTemplates(model.getTemplates());
                }
            }
        }

        List<ValueResolver> valueResolversPar = new ArrayList<>();
        for (Class helper : args.helpers) {
            if (
                ValueResolver.class.isAssignableFrom(helper) &&
                valueResolversPar
                    .stream()
                    .map(v -> v.getClass())
                    .filter(v -> v == helper)
                    .findAny()
                    .isEmpty()
            ) {
                try {
                    Object o = helper.getDeclaredConstructor().newInstance();
                    if (o instanceof ValueResolver) {
                        valueResolversPar.add((ValueResolver) o);
                    } else {
                        throw new IllegalArgumentException(
                            "Could not instantiate value resolver class: " +
                                helper.getName()
                        );
                    }
                } catch (Exception e) {
                    throw new IllegalArgumentException(
                        "Could not load value resolver class: " +
                            helper.getName()
                    );
                }
            }
        }

        Collection<Class> helpersPar = new ArrayList<>();
        if (args.helpers != null) {
            helpersPar.addAll(args.helpers);
        }

        ModelGeneratorContext modelGeneratorContext =
            ModelGeneratorContext.builder()
                .templateLoader(urlTemplateLoader)
                .urlResolver(urlResolver)
                .generatorModel(generatorModel)
                .helpers(helpersPar)
                .valueResolvers(valueResolversPar)
                .contextAccessor(args.contextAccessor)
                .build();

        return modelGeneratorContext;
    }

    @SneakyThrows
    public static void callBindContextForTypeIfCan(
        ModelGeneratorContext generatorContext,
        Class type,
        Object value
    ) {
        if (generatorContext.getContextAccessor() != null) {
            Optional<Method> callMethod = Arrays.stream(
                generatorContext.getContextAccessor().getMethods()
            )
                .filter(
                    m ->
                        m.getName().equals("bindContext") &&
                        Modifier.isPublic(m.getModifiers()) &&
                        Modifier.isStatic(m.getModifiers()) &&
                        m.getParameters().length == 1 &&
                        type.isAssignableFrom(m.getParameters()[0].getType())
                )
                .findFirst();
            if (callMethod.isPresent()) {
                callMethod.get().invoke(null, value);
            }
        }
    }
}
