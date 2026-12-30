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

import com.github.jknack.handlebars.Handlebars;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChainedURLTemplateLoaderTest {

    @TempDir
    Path dir;

    Handlebars handlebars;

    @BeforeEach
    void setUp() throws IOException {
        write("base/part/field.hbs", "field({{ name }})");
        write("base/page.hbs", "{{#each names}}{{> part/field.hbs name=this}};{{/each}}");
        Files.createDirectories(dir.resolve("custom"));

        handlebars = handlebars(dir.resolve("base").toUri(), dir.resolve("custom").toUri());
    }

    private static Handlebars handlebars(URI... roots) {
        ChainedURLTemplateLoader loader = ChainedURLTemplateLoader.createFromURIs(List.of(roots));
        return ModelGeneratorContext.builder().templateLoader(loader).urlResolver(loader)
                .generatorModel(new GeneratorModel()).build().createHandlebars();
    }

    private void write(String path, String content) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private String render(String template) throws IOException {
        return handlebars.compile(template).apply(Map.of("name", "x", "names", List.of("a", "b", "c"))).trim();
    }

    @Test
    void originalIsUsedWithoutOverride() throws IOException {
        assertEquals("field(a);field(b);field(c);", render("page.hbs"));
    }

    @Test
    void overriddenPartialIsUsedEveryTime() throws IOException {
        write("custom/part/field.override.hbs", "custom({{ name }})");

        assertEquals("custom(a);custom(b);custom(c);", render("page.hbs"));
        assertEquals("custom(a);custom(b);custom(c);", render("page.hbs"));
    }

    @Test
    void overriddenTemplateIsUsedEveryTime() throws IOException {
        write("custom/part/field.override.hbs", "custom({{ name }})");

        assertEquals("custom(x)", render("part/field.hbs"));
        assertEquals("custom(x)", render("part/field.hbs"));
    }

    @Test
    void overrideCanIncludeTheOriginalEveryTime() throws IOException {
        write("custom/part/field.override.hbs", "<{{> part/field.hbs }}>");

        assertEquals("<field(a)>;<field(b)>;<field(c)>;", render("page.hbs"));
        assertEquals("<field(a)>;<field(b)>;<field(c)>;", render("page.hbs"));
    }

    @Test
    void overrideCanIncludeTheOriginalMoreThanOnce() throws IOException {
        write("custom/part/field.override.hbs", "{{> part/field.hbs }}+{{> part/field.hbs name='y' }}");

        assertEquals("field(x)+field(y)", render("part/field.hbs"));
    }

    @Test
    void originalCanBeIncludedInEveryNotation() throws IOException {
        for (String include : List.of("{{>part/field.hbs}}", "{{~> part/field.hbs ~}}", "{{> \"part/field.hbs\" }}",
                "{{> 'part/field.hbs' }}", "{{> ./part/field.hbs }}",
                "{{> (lower 'PART/FIELD.HBS') }}", "{{=<% %>=}}<%> part/field.hbs %>", "{{> part/field.hbs name=name }}",
                "{{#> part/field.hbs }}default{{/part/field.hbs}}")) {
            setUp();
            write("custom/part/field.override.hbs", "<" + include + ">");
            assertEquals("<field(x)>", render("part/field.hbs"), include);
        }
    }

    @Test
    void templateWithSimilarNameIsNotTheOriginal() throws IOException {
        write("base/part/field.hbs.hbs", "other");
        write("base/my/part/field.hbs", "my");
        write("custom/part/field.override.hbs", "{{> part/field.hbs.hbs }};{{> my/part/field.hbs }}");

        assertEquals("other;my", render("part/field.hbs"));
    }

    @Test
    void overrideLoadedByItsOwnNameIsAppliedOnce() throws IOException {
        write("custom/part/field.override.hbs", "<{{> part/field.hbs }}>");

        assertEquals("<field(x)>", render("part/field.override.hbs"));
        assertEquals("<field(x)>", render("part/field.hbs"));
    }

    @Test
    void recursiveOriginalUsesTheOverrideOnEveryLevel() throws IOException {
        write("base/tree.hbs", "{{ name }}{{#each children}}{{> tree.hbs }}{{/each}}");
        write("custom/tree.override.hbs", "({{> tree.hbs }})");

        assertEquals("(1(2(3)))", handlebars.compile("tree.hbs").apply(Map.of("name", "1", "children", List.of(
                Map.of("name", "2", "children", List.of(Map.of("name", "3", "children", List.of())))))));
    }

    @Test
    void overrideIsUsedByParallelThreads() throws IOException {
        write("custom/part/field.override.hbs", "<{{> part/field.hbs }}>");

        assertTrue(IntStream.range(0, 200).parallel().mapToObj(i -> {
            try {
                return render("page.hbs");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }).allMatch("<field(a)>;<field(b)>;<field(c)>;"::equals));
    }
    @Test
    void textThatLooksLikeAnIncludeIsNotChanged() throws IOException {
        write("custom/part/field.override.hbs", "\\{{> part/field.hbs }}|{{{{raw}}}}{{>part/field.hbs}}{{{{/raw}}}}");
        handlebars.registerHelper("raw", (context, options) -> options.fn());

        assertEquals("{{> part/field.hbs }}|{{>part/field.hbs}}", render("part/field.hbs"));
    }

    @Test
    void indentedIncludeOfTheOriginal() throws IOException {
        write("base/page.hbs", "begin\n  {{> part/field.hbs }}\nend");
        write("custom/part/field.override.hbs", "<\n  {{> part/field.hbs }}\n>\n");

        for (int i = 0; i < 2; i++) {
            assertEquals("begin<field(x)>end", render("page.hbs").replaceAll("\\s", ""));
        }
    }

    @Test
    void nameWithTheSuffixTwiceCanBeOverridden() throws IOException {
        write("base/a.hbs.hbs", "original");
        write("custom/a.hbs.override.hbs", "custom {{> a.hbs.hbs }}");

        assertEquals("custom original", render("a.hbs.hbs"));
    }

    @Test
    void overrideInJar() throws IOException {
        Path jar = dir.resolve("templates.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, String> e : Map.of("base/part/field.hbs", "original",
                    "custom/part/field.override.hbs", "custom {{> part/field.hbs }}").entrySet()) {
                out.putNextEntry(new JarEntry(e.getKey()));
                out.write(e.getValue().getBytes());
            }
        }

        for (String end : List.of("", "/")) {
            handlebars = handlebars(URI.create("jar:" + jar.toUri() + "!/base" + end),
                    URI.create("jar:" + jar.toUri() + "!/custom" + end));
            for (String name : List.of("part/field.hbs", "part/field.hbs", "/part/field.hbs", "./part/field.hbs")) {
                assertEquals("custom original", render(name), name);
            }
        }
    }
}
