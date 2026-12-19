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
package jsyntaxpane.util;


/**
 * Don't we all need one of those?
 *
 * @author Ayman Al-Sairafi
 */
public class StringUtils {

    /**
     * Performs a String startsWith match with support for CamelCase.
     * @param word full word
     * @param abbr abbreviated word
     * @return true if the word startsWith abbr, or if abbr is a prefix of the word's first
     * character followed by its uppercase characters
     */
    public static boolean camelCaseMatch(String word, String abbr) {
        if (word.startsWith(abbr)) {
            return true;
        }
        if (word.isEmpty() || abbr.length() > word.length() || abbr.isEmpty() || word.charAt(0) != abbr.charAt(0)) {
            return false;
        }
        int next = 1;
        for (int i = 1; i < word.length() && next < abbr.length(); i++) {
            char c = word.charAt(i);
            if (Character.isUpperCase(c)) {
                if (c != abbr.charAt(next)) {
                    return false;
                }
                next++;
            }
        }
        return next == abbr.length();
    }
}
