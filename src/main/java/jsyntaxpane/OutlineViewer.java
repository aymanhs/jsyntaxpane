/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import javax.swing.JEditorPane;
import javax.swing.JFrame;
import jsyntaxpane.components.OutlinePanel;

/** The {@link SyntaxTester}'s outline window: an {@link OutlinePanel} in a frame. */
final class OutlineViewer extends JFrame {
    final OutlinePanel panel;

    OutlineViewer(JEditorPane target) {
        super("Outline");
        panel = new OutlinePanel(target);
        add(panel);
        setSize(320, 600);
        setLocationRelativeTo(target);
        setLocation(getX() + target.getWidth() / 2 + 170, getY());
    }

    @Override
    public void dispose() {
        panel.dispose();
        super.dispose();
    }
}
