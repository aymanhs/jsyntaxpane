/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.actions;

import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.LocationPopup;
import jsyntaxpane.components.Navigation;
import jsyntaxpane.outline.OutlineNode;
import jsyntaxpane.outline.SymbolSource;
import jsyntaxpane.outline.Symbols;

/**
 * Goes to where the name under the caret is declared, as the document's outline knows it. With several
 * candidates (overloads, the same name in other classes) they are listed, the likeliest first. On a
 * declaration it lists the usages instead. Use {@code navigate-back} to return.
 */
public class GoToDefinitionAction extends DefaultSyntaxAction {
    public GoToDefinitionAction() {
        super("goto-definition");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (sdoc == null || !(target instanceof JEditorPane editor)) {
            return;
        }
        jump(editor, sdoc, dot);
    }

    /** Does what the action does at an offset; false if there was nothing to go to. */
    public static boolean jump(JEditorPane editor, SyntaxDocument sdoc, int offset) {
        Symbols.Target at = Symbols.resolve(sdoc, offset);
        if (at == null) {
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        List<OutlineNode> found = at.definitions();
        SymbolSource source = SymbolSource.of(editor);
        if (found.isEmpty()) {
            if (at.onDeclaration()) {
                return showUsages(editor, sdoc, at, source, offset);
            }
            List<SymbolSource.Place> elsewhere = source == null ? List.of() : source.definitions(editor, at);
            if (!elsewhere.isEmpty()) {
                showPlaces(editor, at.name(), elsewhere, offset);
                return true;
            }
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        if (found.size() == 1) {
            Navigation.jump(editor, found.get(0).nameStart(), found.get(0).nameEnd());
            return true;
        }
        List<LocationPopup.Location> places = new ArrayList<>();
        for (OutlineNode node : found) {
            try {
                int line = sdoc.getDefaultRootElement().getElementIndex(node.nameStart()) + 1;
                String text = sdoc.getText(node.start(), Math.max(0, Math.min(sdoc.getLength(), node.nameEnd()) - node.start()));
                places.add(new LocationPopup.Location(node.nameStart(), node.nameEnd(),
                        line + "  " + text.strip(), node.kind()));
            } catch (BadLocationException ex) {
                // the entry is outside the document: skip it
            }
        }
        LocationPopup.show(editor, "Definitions of " + at.name(), places, offset);
        return true;
    }

    private static boolean showUsages(JEditorPane editor, SyntaxDocument sdoc, Symbols.Target at, SymbolSource source,
            int offset) {
        if (source != null && at.local() == null && source.findUsages(editor, at)) {
            return true;
        }
        return FindUsagesAction.show(editor, sdoc, at, offset);
    }

    private static void showPlaces(JEditorPane editor, String name, List<SymbolSource.Place> places, int offset) {
        if (places.size() == 1) {
            places.get(0).open().run();
            return;
        }
        List<LocationPopup.Location> locations = new ArrayList<>();
        for (SymbolSource.Place place : places) {
            locations.add(new LocationPopup.Location(0, 0, place.label(), place.kind(), place.open()));
        }
        LocationPopup.show(editor, "Definitions of " + name, locations, offset);
    }
}
