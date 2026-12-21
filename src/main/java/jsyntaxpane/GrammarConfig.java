/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import jsyntaxpane.lexers.Header;
import jsyntaxpane.util.Configuration;

/**
 * Turns the header of a grammar ({@link Header}) into kit properties, the keys a kit's configuration has
 * always used ({@code Action.*}, {@code PopupMenu}, {@code Components}, ...). See docs/SYNTAX.md.
 */
final class GrammarConfig {
    private static final Logger LOG = Logger.getLogger(GrammarConfig.class.getName());
    private static final String KEYWORD_PROVIDER = "jsyntaxpane.completion.KeywordCompletionProvider";
    private static final Map<String, String> PAIR_ACTIONS = Map.of("()", "parenthesis", "[]", "brackets",
            "''", "quotes", "\"\"", "double-quotes");

    private GrammarConfig() {}

    /**
     * Compiles a header, layered above {@code parent}. Translations are read from
     * {@code jsyntaxpane/<grammar>_<locale>.properties} on the class path.
     */
    static Map<String, String> compile(Header h, Configuration parent, String grammar, Locale locale) {
        Map<String, String> p = new LinkedHashMap<>();
        comment(h, p);
        autoclose(h, p);
        if (h.dedent()) {
            p.put("Action.close-curly", "jsyntaxpane.actions.JUnindentAction, typed }");
        }
        if (h.blocks() != null) {
            p.put("Action.jindent", "jsyntaxpane.actions.IndentBlockAction, ENTER");
            p.put("Action.jindent.Openers", h.blocks().stream().map(o -> "\"" + o + "\"").collect(java.util.stream.Collectors.joining(" ")));
        }
        if (h.outline() != null) {
            p.put("Action.show-outline", "jsyntaxpane.actions.ShowOutlineAction, control F12");
            p.put("Action.show-outline.MenuText", "Show Outline");
            p.put("Action.show-outline.ToolTip", "Show the declarations of the document (type to filter)");
            p.put("Action.toggle-outline", "jsyntaxpane.actions.ToggleComponentAction, control shift F12");
            p.put("Action.toggle-outline.MenuText", "Toggle Outline Panel");
            p.put("Action.toggle-outline.Component", "jsyntaxpane.components.OutlineComponent");
            p.put("Action.goto-definition", "jsyntaxpane.actions.GoToDefinitionAction, F12");
            p.put("Action.goto-definition.MenuText", "Go to Definition");
            p.put("Action.goto-definition.ToolTip", "Go to where the name under the caret is declared (Ctrl+click)");
            p.put("Action.find-usages", "jsyntaxpane.actions.FindUsagesAction, shift F12");
            p.put("Action.find-usages.MenuText", "Find Usages");
            p.put("Action.find-usages.ToolTip", "List where the name under the caret is used in this document");
            p.put("Action.navigate-back", "jsyntaxpane.actions.NavigateBackAction, alt LEFT");
            p.put("Action.navigate-back.MenuText", "Navigate Back");
            p.put("Action.navigate-back.ToolTip", "Return to where the caret was before the last jump");
            addComponent(parent, p, "jsyntaxpane.components.DefinitionLinks");
            p.put("Action.toggle-breadcrumbs", "jsyntaxpane.actions.ToggleComponentAction, control alt B");
            p.put("Action.toggle-breadcrumbs.MenuText", "Toggle Breadcrumbs");
            p.put("Action.toggle-breadcrumbs.Component", "jsyntaxpane.components.BreadcrumbComponent");
            p.put("Action.toggle-sticky-scroll", "jsyntaxpane.actions.ToggleComponentAction, control alt S");
            p.put("Action.toggle-sticky-scroll.MenuText", "Toggle Sticky Scroll");
            p.put("Action.toggle-sticky-scroll.Component", "jsyntaxpane.components.StickyScrollComponent");
            addComponent(parent, p, "jsyntaxpane.components.StickyScrollComponent");
        }
        if (h.fold() != null) {
            p.put("Action.toggle-fold", "jsyntaxpane.actions.FoldActions$Toggle, control shift MINUS");
            p.put("Action.toggle-fold.MenuText", "Fold / Unfold");
            p.put("Action.toggle-fold.ToolTip", "Collapse or expand the block at the caret");
            p.put("Action.fold-all", "jsyntaxpane.actions.FoldActions$CollapseAll, control alt MINUS");
            p.put("Action.fold-all.MenuText", "Fold All");
            p.put("Action.unfold-all", "jsyntaxpane.actions.FoldActions$ExpandAll, control alt EQUALS");
            p.put("Action.unfold-all.MenuText", "Unfold All");
            addComponent(parent, p, "jsyntaxpane.components.FoldComponent");
        }
        p.put("Action.toggle-minimap", "jsyntaxpane.actions.ToggleComponentAction, control alt M");
        p.put("Action.toggle-minimap.MenuText", "Toggle Minimap");
        p.put("Action.toggle-minimap.Component", "jsyntaxpane.components.MinimapComponent");
        List<String> languageActions = new ArrayList<>();
        if (h.semicolon()) {
            p.put("Action.semicolon", "jsyntaxpane.actions.SemicolonAction, control SEMICOLON");
            p.put("Action.semicolon.MenuText", "Add Semicolon");
            p.put("Action.semicolon.ToolTip", "Add a ';' at the end of the statement if it needs one");
            languageActions.add("semicolon");
        }
        mark(h, parent, p, languageActions);
        completions(h, grammar, p);
        actions(h, parent, p, languageActions);
        popup(h, grammar, p, languageActions);
        p.putAll(h.config());
        translate(grammar, locale, p);
        return p;
    }

    private static void comment(Header h, Map<String, String> p) {
        List<String> c = h.comment();
        if (c == null) {
            return;
        }
        if (c.size() == 1) {
            p.put("Action.toggle-comments.LineComments", "\"" + c.get(0) + "\"");
        } else {
            p.put("Action.toggle-comments", "jsyntaxpane.actions.TemplateAction, control SLASH");
            p.put("Action.toggle-comments.MenuText", "Comment Block");
            p.put("Action.toggle-comments.MustHaveSelection", "true");
            p.put("Action.toggle-comments.Template", c.get(0) + " #{selection} " + c.get(1));
        }
    }

    private static void autoclose(Header h, Map<String, String> p) {
        if (h.autoclose() == null) {
            return;
        }
        PAIR_ACTIONS.forEach((pair, action) -> {
            if (!h.autoclose().contains(pair)) {
                p.put("Action." + action, "");
            }
        });
    }

    /** Adds a component class to the {@code Components} list of the kit. */
    private static void addComponent(Configuration parent, Map<String, String> p, String className) {
        String components = p.getOrDefault("Components", parent.getString("Components", ""));
        if (!components.contains(className)) {
            components = components.isBlank() ? className : components + ", " + className;
        }
        p.put("Components", components);
    }

    private static void mark(Header h, Configuration parent, Map<String, String> p, List<String> languageActions) {
        if (h.mark().isEmpty()) {
            return;
        }
        String token = "jsyntaxpane.components.TokenMarker";
        String components = p.getOrDefault("Components", parent.getString("Components", ""));
        if (!components.contains(token)) {
            components = components.isBlank() ? token : components + ", " + token;
        }
        p.put("Components", components);
        p.put("TokenMarker.TokenTypes", String.join(", ", h.mark()));
        p.put("Action.toggle-token-marker", "jsyntaxpane.actions.ToggleComponentAction, control F3");
        p.put("Action.toggle-token-marker.MenuText", "Toggle Token Marker");
        p.put("Action.toggle-token-marker.Component", token);
        languageActions.add("toggle-token-marker");
    }

    private static void completions(Header h, String grammar, Map<String, String> p) {
        if (!h.completionItems().isEmpty()) {
            return;
        }
        Header.Completions c = h.completions();
        if (c == null) {
            String detected = detectProvider(h.language() != null ? h.language() : grammar, grammar);
            if (detected != null) {
                p.put("Completion.Providers", detected);
            }
            return;
        }
        if (c.provider()) {
            p.put("Completion.Providers", c.value());
        } else {
            String url = c.value().startsWith("res:") ? c.value().substring("res:".length()) : c.value();
            p.put("Completion.Providers", KEYWORD_PROVIDER);
            p.put("Completion.Provider.KeywordCompletionProvider.ItemsURL", url);
        }
    }

    /** {@code jsyntaxpane.completion.<Language>CompletionProvider}, if such a class exists. */
    private static String detectProvider(String language, String grammar) {
        for (String name : List.of(language, grammar)) {
            String simple = name.replaceAll("[^\\p{L}\\p{Nd}]", "");
            if (simple.isEmpty()) {
                continue;
            }
            String cn = "jsyntaxpane.completion." + Character.toUpperCase(simple.charAt(0)) + simple.substring(1)
                    + "CompletionProvider";
            try {
                Class.forName(cn, false, GrammarConfig.class.getClassLoader());
                return cn;
            } catch (ClassNotFoundException | LinkageError ex) {
                // none by that name
            }
        }
        return null;
    }

    private static void actions(Header h, Configuration parent, Map<String, String> p, List<String> languageActions) {
        for (Header.ActionSpec a : h.actions().values()) {
            String base = "Action." + a.name();
            if (a.off()) {
                p.put(base, "");
                continue;
            }
            String clazz = a.clazz();
            if (clazz == null && a.key() != null) {
                String existing = parent.getString(base);
                if (existing == null || existing.isBlank()) {
                    throw new IllegalArgumentException("Action " + a.name() + " has a key but no class, and there is"
                            + " no action of that name to adjust");
                }
                clazz = existing.split("\\s*,\\s*", 2)[0];
            }
            if (clazz != null) {
                p.put(base, a.key() == null ? clazz : clazz + ", " + a.key());
            }
            if (a.text() != null) {
                p.put(base + ".MenuText", a.text());
            }
            if (a.tooltip() != null) {
                p.put(base + ".ToolTip", a.tooltip());
            }
            if (a.icon() != null) {
                p.put(base + ".SmallIcon", a.icon());
            }
            a.set().forEach((name, value) -> p.put(base + "." + name, value));
            if (a.clazz() != null && a.text() != null && !languageActions.contains(a.name())) {
                languageActions.add(a.name());
            }
        }
    }

    private static void popup(Header h, String grammar, Map<String, String> p, List<String> languageActions) {
        if (h.popup() != null) {
            List<String> items = new ArrayList<>();
            items(h.popup(), items, p);
            p.put("PopupMenu", String.join(", ", items));
        } else if (!languageActions.isEmpty()) {
            List<String> items = new ArrayList<>();
            if (languageActions.size() == 1) {
                items.add(languageActions.get(0));
            } else {
                items.add(">" + (h.language() != null ? h.language() : grammar));
                items.addAll(languageActions);
                items.add("<");
            }
            items.add("-");
            p.put("LANGUAGE_MENU", String.join(", ", items));
        }
    }

    private static void items(List<Header.Item> source, List<String> out, Map<String, String> p) {
        for (Header.Item item : source) {
            switch (item) {
                case Header.Entry e -> out.add(e.action());
                case Header.Separator s -> out.add("-");
                case Header.Reference r -> out.add(r.name().equals("default-edit") ? "${DEFAULT_EDIT_MENU}"
                        : "${EDIT_TOOLS_MENU}");
                case Header.Submenu m -> {
                    if (m.id() == null) {
                        out.add(">" + m.title());
                    } else {
                        p.put("Submenu_" + m.id(), m.title());
                        out.add(">${Submenu_" + m.id() + "}");
                    }
                    items(m.items(), out, p);
                    out.add("<");
                }
            }
        }
    }

    /**
     * Applies {@code jsyntaxpane/<grammar>_<language>[_<country>].properties}: {@code action.<name>.text},
     * {@code action.<name>.tooltip} and {@code submenu.<id>} replace the labels of the same name.
     */
    private static void translate(String grammar, Locale locale, Map<String, String> p) {
        List<String> suffixes = new ArrayList<>();
        if (!locale.getLanguage().isEmpty()) {
            suffixes.add("_" + locale.getLanguage());
            if (!locale.getCountry().isEmpty()) {
                suffixes.add("_" + locale.getLanguage() + "_" + locale.getCountry());
            }
        }
        String base = "/jsyntaxpane/" + grammar.toLowerCase(Locale.ROOT);
        for (String suffix : suffixes) {
            try (InputStream in = GrammarConfig.class.getResourceAsStream(base + suffix + ".properties")) {
                if (in == null) {
                    continue;
                }
                Properties bundle = new Properties();
                bundle.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String key : bundle.stringPropertyNames()) {
                    String value = bundle.getProperty(key);
                    String[] parts = key.split("\\.");
                    if (key.startsWith("action.") && key.endsWith(".text")) {
                        p.put("Action." + key.substring(7, key.length() - 5) + ".MenuText", value);
                    } else if (key.startsWith("action.") && key.endsWith(".tooltip")) {
                        p.put("Action." + key.substring(7, key.length() - 8) + ".ToolTip", value);
                    } else if (parts.length == 2 && parts[0].equals("submenu")) {
                        p.put("Submenu_" + parts[1], value);
                    } else {
                        LOG.log(Level.WARNING, "{0}: unknown translation key {1}", new Object[] {base + suffix, key});
                    }
                }
            } catch (IOException ex) {
                LOG.log(Level.WARNING, "cannot read translations " + base + suffix, ex);
            }
        }
    }
}
