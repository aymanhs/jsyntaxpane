/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** The minimap docks beside the editor, draws the tokens and scrolls on click. */
public class MinimapTest {
    @Test
    public void preservesTokenColorsAndWhitespaceInLargeMinimap() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            assertLargeMinimapColors(false);
            assertLargeMinimapColors(true);
        });
    }

    private static void assertLargeMinimapColors(boolean dark) {
        JEditorPane editor = new JEditorPane();
        JScrollPane scroll = new JScrollPane(editor);
        JPanel host = new JPanel(new BorderLayout());
        host.add(scroll, BorderLayout.CENTER);
        editor.setContentType("text/java");
        Color background = dark ? Color.BLACK : Color.WHITE;
        editor.setBackground(background);
        editor.setText("class A {}\n".repeat(5999) + "class A {}");
        host.setSize(600, 200);
        host.doLayout();
        DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
        assertTrue(kit.toggleComponent(editor, "jsyntaxpane.components.MinimapComponent"));
        try {
            JPanel wrapper = (JPanel) host.getComponent(0);
            host.doLayout();
            wrapper.doLayout();
            scroll.doLayout();
            javax.swing.JComponent map = (javax.swing.JComponent)
                    ((BorderLayout) wrapper.getLayout()).getLayoutComponent(BorderLayout.EAST);
            BufferedImage output = new BufferedImage(map.getWidth(), map.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = output.createGraphics();
            try {
                map.paint(graphics);
            } finally {
                graphics.dispose();
            }
            Color keyword = SyntaxStyles.read(kit.getConfig(), dark).getStyle(TokenType.KEYWORD).getColor();
            BufferedImage expected = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = expected.createGraphics();
            try {
                g.setColor(background);
                g.fillRect(0, 0, 1, 1);
                g.setColor(new Color(keyword.getRed(), keyword.getGreen(), keyword.getBlue(), 176));
                g.fillRect(0, 0, 1, 1);
            } finally {
                g.dispose();
            }
            assertEquals(expected.getRGB(0, 0), output.getRGB(1, 40));
            assertEquals(background.getRGB(), output.getRGB(5, 40));
            assertEquals(background.getRGB(), output.getRGB(1, 41));
        } finally {
            kit.toggleComponent(editor, "jsyntaxpane.components.MinimapComponent");
        }
    }

    @Test
    public void docksDrawsAndScrolls() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            JScrollPane scroll = new JScrollPane(editor);
            JPanel host = new JPanel(new BorderLayout());
            host.add(scroll, BorderLayout.CENTER);
            editor.setContentType("text/java");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 400; i++) {
                sb.append("class C").append(i).append(" { int f; }\n");
            }
            editor.setText(sb.toString());
            host.setSize(600, 400);
            host.doLayout();
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            assertTrue(kit.toggleComponent(editor, "jsyntaxpane.components.MinimapComponent"));
            JPanel wrapper = (JPanel) host.getComponent(0);
            assertEquals(scroll, ((BorderLayout) wrapper.getLayout()).getLayoutComponent(BorderLayout.CENTER));
            javax.swing.JComponent map = (javax.swing.JComponent) ((BorderLayout) wrapper.getLayout()).getLayoutComponent(BorderLayout.EAST);
            assertNotNull(map);
            host.doLayout();
            wrapper.doLayout();
            scroll.doLayout();
            BufferedImage img = new BufferedImage(map.getWidth(), map.getHeight(), BufferedImage.TYPE_INT_ARGB);
            map.paint(img.getGraphics());
            // something other than the background was drawn
            int bg = img.getRGB(map.getWidth() / 2, map.getHeight() - 1);
            boolean drawn = false;
            for (int x = 1; x < 30 && !drawn; x++) {
                for (int y = 0; y < map.getHeight(); y++) {
                    if (img.getRGB(x, y) != bg) {
                        drawn = true;
                        break;
                    }
                }
            }
            assertTrue(drawn);
            // click in the middle scrolls the view down
            int before = scroll.getViewport().getViewPosition().y;
            for (java.awt.event.MouseListener l : map.getMouseListeners()) {
                l.mousePressed(new java.awt.event.MouseEvent(map, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, 5, map.getHeight() / 2, 1, false));
            }
            assertTrue(scroll.getViewport().getViewPosition().y > before);
            assertTrue(!kit.toggleComponent(editor, "jsyntaxpane.components.MinimapComponent"));
            assertEquals(scroll, host.getComponent(0));
        });
    }
}
