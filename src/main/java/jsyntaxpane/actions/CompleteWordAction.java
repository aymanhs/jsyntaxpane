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
package jsyntaxpane.actions;

import java.util.List;
import javax.swing.text.JTextComponent;
import jsyntaxpane.CompletionProvider;
import jsyntaxpane.WordCompletionProvider;

/**
 * Completes the word at the caret from the other words in this document (the vim Ctrl-N idea). It is language
 * agnostic and ignores the registry: it is a {@link CompletionAction} with a fixed
 * {@link WordCompletionProvider}.
 *
 * The word pattern is configurable with {@code ACTION_NAME.WordsRegexp}; the default is {@code \w+}.
 *
 * @author Ayman Al-Sairafi
 */
public class CompleteWordAction extends CompletionAction {

    private final WordCompletionProvider words = new WordCompletionProvider();

    public CompleteWordAction() {
        super("COMPLETE_WORD");
    }

    @Override
    protected List<CompletionProvider> providersFor(JTextComponent target) {
        return List.of(words);
    }

    public void setWordsRegexp(String value) {
        words.setWordsRegexp(value);
    }
}
