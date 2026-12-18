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

import java.util.Map;

/**
 * Optional second role of a registered {@link CompletionProvider}: it also supplies abbreviations
 * ({@code abbr -> template}, e.g. {@code psvm}). Nothing extra to register: the Tab key and the abbreviations
 * list (F8) use whatever registered providers for the editor's content type implement this.
 */
public interface AbbreviationProvider {

    /** Abbreviation to template; templates use {@code #{p:default}}, {@code #{selection}} and {@code \n}. */
    Map<String, String> abbreviations();
}
