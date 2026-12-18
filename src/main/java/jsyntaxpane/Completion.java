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

/**
 * One completion candidate.
 *
 * @param label      text shown in the list, and matched against what the user typed
 * @param insertText text that replaces the typed prefix when chosen
 * @param detail     optional secondary text shown after the label (a type, a signature...), may be null
 * @param snippet    true if insertText is a template ({@code #{p:default}}, {@code #{selection}}, {@code \n}
 *                   lines) to be expanded, false for plain text
 */
public record Completion(String label, String insertText, String detail, boolean snippet) {

    public Completion(String label, String insertText, String detail) {
        this(label, insertText, detail, false);
    }

    /** A template candidate, e.g. an abbreviation. */
    public static Completion snippet(String label, String template, String detail) {
        return new Completion(label, template, detail, true);
    }

    /** A candidate whose label and inserted text are the same. */
    public static Completion of(String text) {
        return new Completion(text, text, null);
    }

    public static Completion of(String label, String insertText) {
        return new Completion(label, insertText, null);
    }

    @Override
    public String toString() {
        return label;
    }
}
