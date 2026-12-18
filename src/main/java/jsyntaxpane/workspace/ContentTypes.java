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
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import jsyntaxpane.util.JarServiceProvider;

/**
 * Maps file names to jsyntaxpane content types (the {@code text/java} of {@code editor.setContentType}), from
 * {@code jsyntaxpane/workspace/extensions.properties}. Applications can add their own with {@link #register}.
 */
public final class ContentTypes {

    /** Used when nothing matches. */
    public static final String DEFAULT = "text/plain";
    private static final Map<String, String> TYPES = new ConcurrentHashMap<>();

    static {
        JarServiceProvider.readProperties("jsyntaxpane/workspace/extensions")
                .forEach((k, v) -> TYPES.put(k.toString().toLowerCase(Locale.ROOT), v.toString().strip()));
    }

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("c", "C"), Map.entry("cpp", "C++"), Map.entry("dosbatch", "DOS Batch"),
            Map.entry("xhtml", "HTML"), Map.entry("jflex", "JFlex"), Map.entry("tal", "TAL"),
            Map.entry("sql", "SQL"), Map.entry("xml", "XML"), Map.entry("json", "JSON"), Map.entry("yaml", "YAML"),
            Map.entry("toml", "TOML"), Map.entry("javascript", "JavaScript"), Map.entry("js", "JavaScript"),
            Map.entry("typescript", "TypeScript"), Map.entry("plain", "Plain Text"), Map.entry("xpath", "XPath"));

    private ContentTypes() {
    }

    /** Maps an extension (no dot) or a whole file name, e.g. {@code register("jsonc", "text/json")}. */
    public static void register(String extensionOrName, String contentType) {
        TYPES.put(extensionOrName.toLowerCase(Locale.ROOT), contentType);
    }

    /** The content type for the file, by its whole name first and then by its extension. */
    public static String forFile(Path file) {
        Path fn = file.getFileName();
        String name = (fn == null ? file.toString() : fn.toString()).toLowerCase(Locale.ROOT);
        String type = TYPES.get(name);
        if (type == null) {
            int dot = name.lastIndexOf('.');
            type = dot >= 0 ? TYPES.get(name.substring(dot + 1)) : null;
        }
        return type == null ? DEFAULT : type;
    }

    /** A readable language name for a content type: {@code text/cpp} is "C++", {@code text/java} is "Java". */
    public static String displayName(String contentType) {
        String sub = contentType.substring(contentType.indexOf('/') + 1).toLowerCase(Locale.ROOT);
        String name = NAMES.get(sub);
        return name != null ? name : sub.isEmpty() ? contentType : Character.toUpperCase(sub.charAt(0)) + sub.substring(1);
    }
}
