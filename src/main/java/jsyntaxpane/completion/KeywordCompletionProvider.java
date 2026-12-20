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

import java.util.ArrayList;
import java.util.List;
import jsyntaxpane.Completion;
import jsyntaxpane.CompletionContext;
import jsyntaxpane.CompletionProvider;
import jsyntaxpane.util.JarServiceProvider;

/**
 * Example provider: a fixed list of words (keywords, API names...) read from a text file, one per line.
 * Configure with {@code ItemsURL}, or pass the items to the constructor.
 */
public class KeywordCompletionProvider implements CompletionProvider {

    private List<Completion> items = List.of();

    public KeywordCompletionProvider() {
    }

    public KeywordCompletionProvider(List<String> words) {
        setItems(words);
    }

    /** A class path resource (see {@link JarServiceProvider#readLines}) or a URL such as {@code https://...}. */
    public void setItemsURL(String url) {
        if (url.matches("[A-Za-z][A-Za-z0-9+.-]*://.*")) {
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                    java.net.URI.create(url).toURL().openStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                setItems(reader.lines().map(String::trim).toList());
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException("Cannot read completions from " + url, ex);
            }
        } else {
            setItems(JarServiceProvider.readLines(url));
        }
    }

    public void setItems(List<String> words) {
        List<Completion> list = new ArrayList<>(words.size());
        for (String w : words) {
            if (!w.isBlank()) {
                list.add(Completion.of(w.strip()));
            }
        }
        items = list;
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    @Override
    public List<Completion> complete(CompletionContext ctx) {
        // not after a member access (foo.<here>)
        return ctx.textBeforePrefix(1).equals(".") ? List.of() : items;
    }
}
