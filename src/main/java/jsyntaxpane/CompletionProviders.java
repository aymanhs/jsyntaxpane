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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import jsyntaxpane.completion.KeywordCompletionProvider;
import jsyntaxpane.util.Configuration;
import jsyntaxpane.util.ReflectUtils;

/**
 * Application-wide registry of {@link CompletionProvider}s by content type (e.g. {@code "text/java"}). Every
 * editor of that content type offers them from its completion action, including editors created later.
 */
public final class CompletionProviders {

    private static final Map<String, List<CompletionProvider>> BY_TYPE = new ConcurrentHashMap<>();
    private static final Map<String, AbbreviationCompletionProvider> GRAMMAR_ABBREVIATIONS = new HashMap<>();
    private static final Map<String, KeywordCompletionProvider> GRAMMAR_COMPLETIONS = new HashMap<>();

    private CompletionProviders() {
    }

    public static synchronized void register(String contentType, CompletionProvider provider) {
        BY_TYPE.computeIfAbsent(key(contentType), k -> new CopyOnWriteArrayList<>()).add(provider);
    }

    public static synchronized void unregister(String contentType, CompletionProvider provider) {
        List<CompletionProvider> l = BY_TYPE.get(key(contentType));
        if (l != null) {
            l.remove(provider);
        }
    }

    /** Removes every provider registered for the content type, including the bundled examples. */
    public static synchronized void clear(String contentType) {
        BY_TYPE.remove(key(contentType));
    }

    /** Providers registered for the content type, in registration order (never null). */
    public static List<CompletionProvider> forContentType(String contentType) {
        List<CompletionProvider> l = contentType == null ? null : BY_TYPE.get(key(contentType));
        return l == null ? List.of() : List.copyOf(l);
    }

    /** Abbreviations of all registered providers of the content type that implement {@link AbbreviationProvider}. */
    public static Map<String, String> abbreviations(String contentType) {
        return abbreviations(forContentType(contentType));
    }

    static Map<String, String> abbreviations(List<CompletionProvider> providers) {
        Map<String, String> all = new HashMap<>();
        for (CompletionProvider p : providers) {
            if (p instanceof AbbreviationProvider ap) {
                all.putAll(ap.abbreviations());
            }
        }
        return all;
    }

    static synchronized List<CompletionProvider> withoutGrammarProviders(String contentType) {
        String type = key(contentType);
        CompletionProvider abbs = GRAMMAR_ABBREVIATIONS.get(type);
        CompletionProvider words = GRAMMAR_COMPLETIONS.get(type);
        return forContentType(contentType).stream().filter(provider -> provider != abbs && provider != words).toList();
    }

    static synchronized void registerGrammarProviders(String contentType, Map<String, String> abbreviations,
            List<String> completionItems) {
        String type = key(contentType);
        AbbreviationCompletionProvider abbs = null;
        if (!abbreviations.isEmpty()) {
            abbs = new AbbreviationCompletionProvider();
            abbreviations.forEach(abbs::add);
        }
        replaceGrammarProvider(type, GRAMMAR_ABBREVIATIONS, abbs);
        KeywordCompletionProvider words = completionItems.isEmpty() ? null : new KeywordCompletionProvider(completionItems);
        replaceGrammarProvider(type, GRAMMAR_COMPLETIONS, words);
    }

    private static <T extends CompletionProvider> void replaceGrammarProvider(String type, Map<String, T> registered,
            T provider) {
        T previous = registered.remove(type);
        List<CompletionProvider> providers = BY_TYPE.get(type);
        int index = previous == null || providers == null ? -1 : providers.indexOf(previous);
        if (provider != null) {
            registered.put(type, provider);
            if (index >= 0) {
                providers.set(index, provider);
            } else {
                register(type, provider);
            }
        } else if (index >= 0) {
            providers.remove(index);
        }
    }

    /**
     * Creates and registers the providers a kit config lists, for the kit's content type:
     * <pre>
     * Completion.Providers = com.acme.MyProvider, jsyntaxpane.completion.KeywordCompletionProvider
     * Completion.Provider.KeywordCompletionProvider.ItemsURL = ${class_path}/keywords.txt
     * </pre>
     * (properties are applied with {@code setXxx(String)} setters). Called once per kit by the kit config loader.
     */
    static void registerFromConfig(String contentType, Configuration config) {
        String classes = config.getString("Completion.Providers");
        if (classes == null || classes.isBlank()) {
            return;
        }
        for (String cn : Configuration.COMMA_SEPARATOR.split(classes.trim())) {
            if (cn.isEmpty()) {
                continue;
            }
            try {
                CompletionProvider p = (CompletionProvider) Class.forName(cn).getDeclaredConstructor().newInstance();
                String simple = cn.substring(cn.lastIndexOf('.') + 1);
                Pattern keys = Pattern.compile("Completion\\.Provider\\." + Pattern.quote(simple) + "\\.((\\w|-)+)");
                for (Configuration.StringKeyMatcher m : config.getKeys(keys)) {
                    ReflectUtils.callSetter(p, m.group1, m.value);
                }
                register(contentType, p);
            } catch (ReflectiveOperationException | ClassCastException ex) {
                throw new IllegalArgumentException("Cannot create completion provider " + cn, ex);
            }
        }
    }

    private static String key(String contentType) {
        return contentType.toLowerCase(Locale.ROOT).strip();
    }
}
