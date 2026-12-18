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

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Supplies completion candidates. This is the extension point: jsyntaxpane ships only the language-agnostic
 * {@link WordCompletionProvider}; anything that understands a language (keywords, members, imports...) is a
 * provider written by the application. A provider works on text only ({@link CompletionContext} in,
 * {@link Completion}s out); showing the popup and applying the choice is jsyntaxpane's job.
 *
 * <p>Attach providers to a content type, so every editor of that type gets them:
 * <pre>
 * CompletionProviders.register("text/java", new MyJavaProvider());
 * </pre>
 * or per kit in its config (instances are created from the class name; properties via {@code setXxx(String)}):
 * <pre>
 * Action.complete = jsyntaxpane.actions.CompletionAction, control SPACE
 * Action.complete.Providers = com.acme.MyProvider, jsyntaxpane.completion.KeywordCompletionProvider
 * Action.complete.Provider.KeywordCompletionProvider.ItemsURL = ${class_path}/keywords.txt
 * </pre>
 *
 * <p>{@link #complete} is called on the EDT: return the full candidate set quickly; the popup filters by prefix
 * (camel-case aware) as the user keeps typing. A provider that needs to wait (a language server, a network call)
 * overrides {@link #completeAsync} instead and completes the future from any thread: the popup shows what the
 * other providers returned at once, and adds these candidates when they arrive.
 */
@FunctionalInterface
public interface CompletionProvider {

    /**
     * @param ctx editor, caret and typed prefix
     * @return candidates, or an empty list / null when this provider has nothing to offer at this position
     */
    List<Completion> complete(CompletionContext ctx);

    /**
     * Asynchronous variant, what the editor actually calls. The default completes immediately with
     * {@link #complete}. The context is immutable text, safe to use from other threads (the document's text should
     * be read up front with {@link CompletionContext#text()}).
     */
    default CompletableFuture<List<Completion>> completeAsync(CompletionContext ctx) {
        return CompletableFuture.completedFuture(complete(ctx));
    }
}
