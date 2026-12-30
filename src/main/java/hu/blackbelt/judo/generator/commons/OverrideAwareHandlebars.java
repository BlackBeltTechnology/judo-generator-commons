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
import com.github.jknack.handlebars.Parser;
import com.github.jknack.handlebars.ParserFactory;
import com.github.jknack.handlebars.io.TemplateLoader;

/**
 * Handlebars which lets an <code>.override.hbs</code> template include the template it overrides by its own name.
 * A partial keeps the loader that {@link #getLoader()} returns while its template is parsed, so the partials written in
 * an override get {@link ChainedURLTemplateLoader#insideTemplate(String)}. All others get the normal loader.
 */
class OverrideAwareHandlebars extends Handlebars {

    private final ThreadLocal<TemplateLoader> parsingLoader = new ThreadLocal<>();

    OverrideAwareHandlebars(final TemplateLoader loader) {
        super(loader);
        ParserFactory defaultFactory = getParserFactory();
        with((ParserFactory) (handlebars, start, end) -> {
            Parser parser = defaultFactory.create(handlebars, start, end);
            return source -> {
                TemplateLoader previous = parsingLoader.get();
                TemplateLoader base = super.getLoader();
                parsingLoader.set(base instanceof ChainedURLTemplateLoader
                        ? ((ChainedURLTemplateLoader) base).insideTemplate(source.filename()) : base);
                try {
                    return parser.parse(source);
                } finally {
                    if (previous == null) {
                        parsingLoader.remove();
                    } else {
                        parsingLoader.set(previous);
                    }
                }
            };
        });
    }

    @Override
    public TemplateLoader getLoader() {
        TemplateLoader current = parsingLoader == null ? null : parsingLoader.get();
        return current != null ? current : super.getLoader();
    }
}
