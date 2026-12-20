/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import jsyntaxpane.outline.OutlineKind;

/** The small round letter badges shown for outline kinds: blue types, green functions, orange data. */
final class OutlineIcons {
    private static final Color TYPE = new Color(0x2674c4);
    private static final Color FUNCTION = new Color(0x3a9a4f);
    private static final Color DATA = new Color(0xd57012);

    private OutlineIcons() {}

    static Icon icon(OutlineKind kind) {
        return new Badge(letter(kind), kind.container() ? TYPE : kind.function() ? FUNCTION : DATA);
    }

    private record Badge(String letter, Color color) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(x, y, 14, 14);
            g2.setColor(Color.WHITE);
            g2.setFont(g2.getFont().deriveFont(Font.BOLD, 10f));
            int width = g2.getFontMetrics().stringWidth(letter);
            g2.drawString(letter, x + (14 - width) / 2, y + 11);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }


    static String letter(OutlineKind kind) {
            return switch (kind) {
                case CLASS -> "C";
                case INTERFACE -> "I";
                case ENUM -> "E";
                case STRUCT -> "S";
                case RECORD -> "R";
                case TRAIT -> "T";
                case MODULE -> "M";
                case ANNOTATION -> "@";
                case IMPL -> "P";
                case FUNCTION -> "F";
                case METHOD -> "m";
                case CONSTRUCTOR -> "c";
                case FIELD -> "f";
                case CONSTANT -> "k";
                case VARIABLE -> "v";
                case PROPERTY -> "p";
                case ENUM_CONSTANT -> "e";
                case HEADING -> "#";
                case SECTION -> "s";
                case KEY -> "y";
                case ALIAS -> "a";
            };
        }
}
