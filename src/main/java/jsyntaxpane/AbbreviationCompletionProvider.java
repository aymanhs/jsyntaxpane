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
package jsyntaxpane;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import jsyntaxpane.util.JarServiceProvider;

/**
 * Abbreviations as both roles: expanded by Tab ({@link AbbreviationProvider}) and offered in the completion
 * popup (choosing one expands its template). Configure with {@code AbbreviationsURL} (a properties file of
 * {@code abbr=template}), or fill it with {@link #add}.
 */
public class AbbreviationCompletionProvider implements CompletionProvider, AbbreviationProvider {

    private final Map<String, String> abbs = new TreeMap<>();

    public void setAbbreviationsURL(String url) {
        abbs.putAll(JarServiceProvider.readStringsMap(url));
    }

    public AbbreviationCompletionProvider add(String abbr, String template) {
        abbs.put(abbr, template);
        return this;
    }

    @Override
    public Map<String, String> abbreviations() {
        return abbs;
    }

    @Override
    public List<Completion> complete(CompletionContext ctx) {
        if (ctx.textBeforePrefix(1).equals(".")) {
            return List.of();   // not after a member access (foo.<here>)
        }
        List<Completion> list = new ArrayList<>(abbs.size());
        abbs.forEach((abbr, template) -> list.add(Completion.snippet(abbr, template, preview(template))));
        return list;
    }

    private static String preview(String template) {
        String first = template.lines().findFirst().orElse("").replaceAll("#\\{(?:p:)?([^}]*)\\}", "$1").strip();
        return template.contains("\n") ? first + " \u2026" : first;
    }
}
