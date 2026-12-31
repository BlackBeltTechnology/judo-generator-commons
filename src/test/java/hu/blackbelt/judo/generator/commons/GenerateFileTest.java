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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.expression.spel.support.StandardEvaluationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** JNG-6537: errors of a template name the template and the reason. */
class GenerateFileTest {

    private static final byte[] BINARY = {0, 1, (byte) 0xff};

    @TempDir
    Path dir;

    private ModelGeneratorContext context;

    @BeforeEach
    void setUp() throws Exception {
        Files.write(dir.resolve("logo.png"), BINARY);
        Files.createFile(dir.resolve("empty.txt"));
        ChainedURLTemplateLoader loader = ChainedURLTemplateLoader.createFromURIs(List.of(dir.toUri()));
        context = ModelGeneratorContext.builder().templateLoader(loader).urlResolver(loader)
                .generatorModel(new GeneratorModel()).build();
    }

    private GeneratedFile generate(GeneratorTemplate template) throws Exception {
        StandardEvaluationContext evaluationContext = new StandardEvaluationContext("model");
        TemplateEvaulator evaulator = template.getTemplateEvalulator(context, evaluationContext);
        Context.Builder contextBuilder = Context.newBuilder("model");
        template.evalToContextBuilder(evaulator, contextBuilder, evaluationContext);
        return ModelGenerator.generateFile(context, evaluationContext, evaulator, template, contextBuilder,
                LoggerFactory.getLogger(GenerateFileTest.class));
    }

    private static GeneratorTemplate copy(String source, String condition) {
        return GeneratorTemplate.generatorTemplateBuilder().name("copyLogo").copy(true).templateName(source)
                .pathExpression("'out/logo.png'").conditionExpression(condition).build();
    }

    @Test
    void copiesTheSource() throws Exception {
        assertArrayEquals(BINARY, generate(copy("logo.png", null)).getContent());
    }

    @Test
    void missingOrEmptySourceNamesTemplateSourceAndTarget() {
        for (String source : List.of("missing.png", "empty.txt")) {
            String message = assertThrows(IllegalArgumentException.class, () -> generate(copy(source, "true"))).getMessage();
            assertTrue(message.contains(source) && message.contains("out/logo.png") && message.contains("copyLogo"), message);
        }
    }

    /** Templates can have a source that exists only when the condition is true. */
    @Test
    void sourceIsNotNeededWhenTheConditionIsFalse() throws Exception {
        GeneratedFile file = generate(copy("missing.png", "false"));

        assertFalse(file.isCondition());
        assertNull(file.getContent());
    }

    @Test
    void failingConditionKeepsTheCause() {
        assertNotNull(assertThrows(IllegalArgumentException.class, () -> generate(copy("logo.png", "#self.foo()"))).getCause());
    }

    @Test
    void failingTemplateContextKeepsTheCause() {
        GeneratorTemplate template = copy("logo.png", null);
        template.setTemplateContext(List.of(new TemplateSpringELExpression("x", "#self.foo()")));

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> generate(template));
        assertTrue(failure.getMessage().contains("#self.foo()"), failure.getMessage());
        assertNotNull(failure.getCause());
    }
}
