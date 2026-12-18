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
import javax.swing.JEditorPane;

/** Notifications from a {@link Workspace}; override only what you need. */
public interface WorkspaceListener {

    /** A file was opened in a new tab (add your own actions or key bindings to the editor here). */
    default void fileOpened(Workspace workspace, Path file, JEditorPane editor) {
    }

    /**
     * The editor got a new document (the language was changed, or the dark mode was switched): re-apply anything
     * you set on the old one, such as word wrap or the indentation preference.
     */
    default void editorReplaced(Workspace workspace, Path file, JEditorPane editor) {
    }

    default void fileSaved(Workspace workspace, Path file) {
    }

    default void fileClosed(Workspace workspace, Path file) {
    }

    /** The selected tab changed; {@code file} is null when no tab is left. */
    default void selectedFileChanged(Workspace workspace, Path file) {
    }
}
