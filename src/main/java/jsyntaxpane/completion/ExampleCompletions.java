/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License
 *       at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jsyntaxpane.completion;

import java.util.LinkedHashMap;
import java.util.Map;
import jsyntaxpane.AbbreviationCompletionProvider;
import jsyntaxpane.CompletionProviders;

/**
 * The completions jsyntaxpane ships as examples, registered by {@code DefaultSyntaxKit.initKit()}:
 * <ul>
 *   <li>keywords (and common library names) for the bundled languages, from
 *       {@code jsyntaxpane/completion/<lang>.keywords.txt}</li>
 *   <li>abbreviations / snippets, from {@code jsyntaxpane/completion/<lang>.abbreviations.properties}
 *       (Java and Groovy: {@link JavaAbbreviationProvider})</li>
 *   <li>member completion by reflection for Java and Groovy</li>
 * </ul>
 * They are ordinary providers in the {@link CompletionProviders} registry: an application can add its own, or
 * drop these with {@code CompletionProviders.clear("text/java")} and register what it prefers. Copy this class
 * as a starting point for your own languages.
 */
public final class ExampleCompletions {

    private static final String RESOURCES = "jsyntaxpane/completion/";
    private static boolean registered;

    private ExampleCompletions() {
    }

    /** Registers the examples; calling it again does nothing. */
    public static synchronized void registerAll() {
        if (registered) {
            return;
        }
        registered = true;

        for (String type : new String[] {"text/java", "text/groovy"}) {
            CompletionProviders.register(type, new JavaReflectionCompletionProvider());
            CompletionProviders.register(type, new JavaAbbreviationProvider());
            addKeywords(type, type.substring(5));
        }

        // content type -> resource name (lua registers itself through its kit config)
        Map<String, String> others = new LinkedHashMap<>();
        for (String lang : new String[] {"python", "typescript", "go", "rust", "kotlin", "scala", "c", "cpp", "bash",
                "ruby", "sql", "clojure", "dosbatch"}) {
            others.put("text/" + lang, lang);
        }
        others.put("text/javascript", "javascript");
        others.put("text/js", "javascript");
        others.forEach((type, lang) -> {
            addKeywords(type, lang);
            AbbreviationCompletionProvider abbs = new AbbreviationCompletionProvider();
            abbs.setAbbreviationsURL(RESOURCES + lang + ".abbreviations");
            if (!abbs.abbreviations().isEmpty()) {
                CompletionProviders.register(type, abbs);
            }
        });
    }

    private static void addKeywords(String type, String lang) {
        KeywordCompletionProvider keywords = new KeywordCompletionProvider();
        keywords.setItemsURL(RESOURCES + lang + ".keywords.txt");
        if (!keywords.isEmpty()) {
            CompletionProviders.register(type, keywords);
        }
    }
}
