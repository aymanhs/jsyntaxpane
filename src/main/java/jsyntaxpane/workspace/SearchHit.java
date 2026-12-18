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
package jsyntaxpane.workspace;

import java.nio.file.Path;

/**
 * A match of a search in the files of a {@link Workspace}.
 *
 * @param file   the file
 * @param line   1-based line number
 * @param column 0-based column of the match in its line
 * @param length length of the match
 * @param text   the text of the line
 */
public record SearchHit(Path file, int line, int column, int length, String text) {
}
