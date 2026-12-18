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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jsyntaxpane.util.StringUtils;

/**
 * Language-agnostic completion from the words already in the document (like Ctrl-N in vim). Ignores tokens, so it
 * works in every kit. The word pattern defaults to {@code \w+}.
 */
public class WordCompletionProvider implements CompletionProvider {

    private static final Pattern DEFAULT_WORDS = Pattern.compile("\\w+");
    private Pattern wordsPattern = DEFAULT_WORDS;

    public WordCompletionProvider() {
    }

    public WordCompletionProvider(String wordsRegexp) {
        setWordsRegexp(wordsRegexp);
    }

    public void setWordsRegexp(String regexp) {
        wordsPattern = Pattern.compile(regexp);
    }

    @Override
    public List<Completion> complete(CompletionContext ctx) {
        SyntaxDocument sdoc = ctx.doc();
        if (sdoc == null) {
            return List.of();
        }
        String prefix = ctx.prefix();
        Token current = sdoc.getWordAt(ctx.caret(), wordsPattern);
        // the word being typed is not a candidate for itself
        int curStart = current == null ? ctx.prefixStart() : current.start();
        int curEnd = current == null ? ctx.caret() : current.end();
        Set<String> words = new LinkedHashSet<>();
        sdoc.readLock();
        try {
            collect(sdoc.getMatcher(wordsPattern, 0, curStart), prefix, words);
            collect(sdoc.getMatcher(wordsPattern, curEnd, sdoc.getLength() - curEnd), prefix, words);
        } finally {
            sdoc.readUnlock();
        }
        List<Completion> result = new ArrayList<>(words.size());
        for (String w : words) {
            result.add(Completion.of(w));
        }
        return result;
    }

    private static void collect(Matcher m, String prefix, Set<String> out) {
        while (m != null && m.find()) {
            String word = m.group();
            if (StringUtils.camelCaseMatch(word, prefix)) {
                out.add(word);
            }
        }
    }
}
