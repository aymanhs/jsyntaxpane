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
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.LocationPopup;
import jsyntaxpane.outline.Symbols;

/**
 * Lists the places in this document that use the name under the caret, with the line of each. It matches
 * identifiers by text, so a local variable and a field of the same name are not told apart.
 */
public class FindUsagesAction extends DefaultSyntaxAction {
    public FindUsagesAction() {
        super("find-usages");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (sdoc == null || !(target instanceof JEditorPane editor)) {
            return;
        }
        Symbols.Target at = Symbols.resolve(sdoc, dot);
        if (at == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        jsyntaxpane.outline.SymbolSource source = jsyntaxpane.outline.SymbolSource.of(editor);
        if (source == null || at.local() != null || !source.findUsages(editor, at)) {
            show(editor, sdoc, at, dot);
        }
    }

    /** Shows the usages of the target's name; false (with a beep) if it is used nowhere else. */
    static boolean show(JEditorPane editor, SyntaxDocument sdoc, Symbols.Target at, int offset) {
        List<Integer> offsets = Symbols.usages(sdoc, at);
        if (offsets.size() < 2 && !offsets.contains(at.token().start()) || offsets.isEmpty()) {
            Toolkit.getDefaultToolkit().beep();
            return false;
        }
        List<LocationPopup.Location> places = new ArrayList<>();
        Element lines = sdoc.getDefaultRootElement();
        for (int start : offsets) {
            try {
                Element line = lines.getElement(lines.getElementIndex(start));
                String text = sdoc.getText(line.getStartOffset(),
                        Math.max(0, Math.min(line.getEndOffset(), sdoc.getLength() + 1) - 1 - line.getStartOffset()));
                places.add(new LocationPopup.Location(start, start + at.name().length(),
                        (lines.getElementIndex(start) + 1) + "  " + text.strip(), null));
            } catch (BadLocationException ex) {
                // the line is gone: skip it
            }
        }
        LocationPopup.show(editor, "Usages of " + at.name(), places, offset);
        return true;
    }
}
