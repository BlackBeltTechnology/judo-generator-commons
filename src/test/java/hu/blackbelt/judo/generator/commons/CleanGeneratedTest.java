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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanGeneratedTest {

    private static final String ACTOR = "Admin";

    @TempDir
    Path dir;

    private void generate(String... paths) {
        Collection<GeneratedFile> files = new ArrayList<>();
        for (String path : paths) {
            GeneratedFile file = new GeneratedFile();
            file.setPath(path);
            file.setContent(("generated " + path).getBytes(StandardCharsets.UTF_8));
            files.add(file);
        }
        ModelGenerator.writeDirectory(files, dir.toFile(), ModelGenerator.GENERATED_FILES, true);
    }

    private void clean() throws Exception {
        ModelGenerator.cleanGeneratedFromChecksumInDirectory(parameter(), List.of(ACTOR));
    }

    private GeneratorParameter<String> parameter() {
        return GeneratorParameter.<String>generatorParameter()
                .performExecutor(p -> null)
                .targetDirectoryResolver(() -> dir.toFile())
                .discriminatorTargetDirectoryResolver(a -> dir.resolve(a).toFile())
                .discriminatorTargetNameResolver(a -> a)
                .build();
    }

    private boolean exists(String path) {
        return Files.exists(dir.resolve(path));
    }

    private List<String> index() {
        return ModelGenerator.readGeneratedFiles(dir.toFile(), ModelGenerator.GENERATED_FILES).stream()
                .map(GeneratorFileEntry::getPath).collect(Collectors.toList());
    }

    @Test
    void deletesUnchangedGeneratedFilesOnly() throws Exception {
        generate("a.txt", "sub/b.txt");
        Files.writeString(dir.resolve("own.txt"), "own");

        clean();

        assertFalse(exists("a.txt"));
        assertFalse(exists("sub/b.txt"));
        assertTrue(exists("own.txt"));
        assertEquals(List.of(), index());
    }

    @Test
    void keepsEditedFileAndNextGenerationReportsIt() throws Exception {
        generate("a.txt", "b.txt");
        Files.writeString(dir.resolve("b.txt"), "edited");

        clean();

        assertFalse(exists("a.txt"));
        assertEquals("edited", Files.readString(dir.resolve("b.txt")));
        assertEquals(List.of("b.txt"), index());
        assertTrue(assertThrows(IllegalStateException.class, () -> generate("a.txt", "b.txt"))
                .getMessage().contains("b.txt"));
    }

    @Test
    void keepsFilesOfGeneratorIgnore() throws Exception {
        generate("a.txt", "b.txt");
        Files.writeString(dir.resolve(".generator-ignore"), "b.txt");

        clean();

        assertFalse(exists("a.txt"));
        assertTrue(exists("b.txt"));
    }

    @Test
    void keepsFilesWhenChecksumsWereReset() throws Exception {
        generate("a.txt");
        ModelGenerator.resetChecksumsInDirectory(parameter(), List.of(ACTOR));

        clean();

        assertTrue(exists("a.txt"));
        assertDoesNotThrow(() -> generate("a.txt"));
    }

    @Test
    void generationAfterCleanWritesEverythingAgain() throws Exception {
        generate("a.txt", "sub/b.txt");
        clean();

        generate("a.txt", "sub/b.txt");

        assertEquals("generated a.txt", Files.readString(dir.resolve("a.txt")));
        assertTrue(exists("sub/b.txt"));
        assertEquals(List.of("a.txt", "sub/b.txt"), index());
    }

    @Test
    void cleansDirectoriesOfActorsToo() throws Exception {
        Path actorDir = Files.createDirectories(dir.resolve(ACTOR));
        GeneratedFile file = new GeneratedFile();
        file.setPath("c.txt");
        file.setContent("c".getBytes(StandardCharsets.UTF_8));
        ModelGenerator.writeDirectory(List.of(file), actorDir.toFile(), ModelGenerator.GENERATED_FILES + "-" + ACTOR, true);

        clean();

        assertFalse(exists(ACTOR + "/c.txt"));
    }

    @Test
    void doesNothingWithoutGeneratedFiles() throws IOException {
        assertDoesNotThrow(this::clean);

        try (var files = Files.list(dir)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void missingFileIsRemovedFromTheIndex() throws Exception {
        generate("a.txt");
        Files.delete(dir.resolve("a.txt"));

        clean();

        assertEquals(List.of(), index());
    }
}
