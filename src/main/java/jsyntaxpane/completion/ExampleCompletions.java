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

import jsyntaxpane.CompletionProviders;

/**
 * Registers the example providers for Java and Groovy: reflection member completion, the keyword list and
 * the abbreviations. This is all it takes to give every Java editor of an application completion; copy it as a
 * starting point for your own language providers.
 */
public final class ExampleCompletions {

    private static boolean registered;

    private ExampleCompletions() {
    }

    /** Registers the Java and Groovy examples; calling it again does nothing. */
    public static synchronized void registerAll() {
        if (registered) {
            return;
        }
        registered = true;
        KeywordCompletionProvider javaKeywords = new KeywordCompletionProvider();
        javaKeywords.setItemsURL("jsyntaxpane/syntaxkits/javasyntaxkit/combocompletions.txt");
        for (String type : new String[] {"text/java", "text/groovy"}) {
            CompletionProviders.register(type, new JavaReflectionCompletionProvider());
            CompletionProviders.register(type, javaKeywords);
            CompletionProviders.register(type, new JavaAbbreviationProvider());
        }
    }
}
