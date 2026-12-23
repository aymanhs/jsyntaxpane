/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;

/** Small vector icons for the demo toolbars, drawn in the button's text color to suit the look and feel. */
public final class ToolIcons {
    static final int SIZE = 18;

    interface Drawing {
        void draw(Graphics2D g);
    }

    private ToolIcons() {
    }

    static Icon of(Drawing drawing) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    Color color = c instanceof AbstractButton b && !b.isEnabled() ? Color.GRAY : c.getForeground();
                    g.setColor(color);
                    g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    drawing.draw(g);
                } finally {
                    g.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return SIZE;
            }

            @Override
            public int getIconHeight() {
                return SIZE;
            }
        };
    }

    public static Icon folder() {
        return of(g -> {
            Path2D p = new Path2D.Float();
            p.moveTo(2, 14);
            p.lineTo(2, 4);
            p.lineTo(7, 4);
            p.lineTo(9, 6);
            p.lineTo(15, 6);
            p.lineTo(15, 14);
            p.closePath();
            g.draw(p);
        });
    }

    public static Icon dark() {
        return of(g -> {
            g.draw(new Arc2D.Float(2, 2, 14, 14, 0, 360, Arc2D.OPEN));
            g.fill(new Arc2D.Float(2, 2, 14, 14, 90, 180, Arc2D.PIE));
        });
    }

    public static Icon tab() {
        return of(g -> {
            g.drawLine(2, 9, 12, 9);
            g.drawLine(9, 6, 12, 9);
            g.drawLine(9, 12, 12, 9);
            g.drawLine(15, 4, 15, 14);
        });
    }

    public static Icon wrap() {
        return of(g -> {
            g.drawLine(2, 5, 15, 5);
            Path2D p = new Path2D.Float();
            p.moveTo(2, 9);
            p.lineTo(13, 9);
            p.quadTo(16, 9, 16, 12);
            p.quadTo(16, 14, 13, 14);
            p.lineTo(8, 14);
            g.draw(p);
            g.drawLine(8, 14, 10, 12);
            g.drawLine(8, 14, 10, 16);
        });
    }

    public static Icon rainbow() {
        return of(g -> {
            Color[] colors = {new Color(0xE05252), new Color(0xE0A030), new Color(0x4C9F50), new Color(0x4C7FE0)};
            for (int i = 0; i < colors.length; i++) {
                g.setColor(colors[i]);
                int r = 14 - i * 3;
                g.draw(new Arc2D.Float(9 - r / 2f, 15 - r / 2f - 1, r, r, 0, 180, Arc2D.OPEN));
            }
        });
    }

    public static Icon keys() {
        return of(g -> {
            g.drawRoundRect(1, 4, 15, 10, 3, 3);
            for (int i = 0; i < 4; i++) {
                g.fillRect(4 + i * 3, 7, 1, 1);
            }
            g.drawLine(5, 11, 12, 11);
        });
    }

    static Icon grammar() {
        return of(g -> {
            g.drawLine(6, 3, 4, 3);
            g.drawLine(4, 3, 4, 8);
            g.drawLine(4, 8, 2, 9);
            g.drawLine(2, 9, 4, 10);
            g.drawLine(4, 10, 4, 15);
            g.drawLine(4, 15, 6, 15);
            g.drawLine(12, 3, 14, 3);
            g.drawLine(14, 3, 14, 8);
            g.drawLine(14, 8, 16, 9);
            g.drawLine(16, 9, 14, 10);
            g.drawLine(14, 10, 14, 15);
            g.drawLine(14, 15, 12, 15);
        });
    }

    static Icon inspector() {
        return of(g -> {
            g.drawRect(2, 2, 14, 14);
            g.drawLine(2, 8, 16, 8);
            g.drawLine(5, 11, 13, 11);
            g.drawLine(5, 14, 10, 14);
        });
    }

    static Icon run() {
        return of(g -> {
            Path2D p = new Path2D.Float();
            p.moveTo(5, 3);
            p.lineTo(15, 9);
            p.lineTo(5, 15);
            p.closePath();
            g.fill(p);
        });
    }

    public static Icon outline() {
        return of(g -> {
            g.drawLine(3, 3, 3, 14);
            g.drawLine(3, 5, 6, 5);
            g.drawLine(3, 9, 6, 9);
            g.drawLine(3, 14, 6, 14);
            g.drawLine(8, 5, 15, 5);
            g.drawLine(8, 9, 12, 9);
            g.drawLine(8, 14, 14, 14);
        });
    }

    public static Icon breadcrumbs() {
        return of(g -> {
            g.drawLine(2, 6, 4, 9);
            g.drawLine(4, 9, 2, 12);
            g.drawLine(8, 6, 10, 9);
            g.drawLine(10, 9, 8, 12);
            g.drawLine(13, 6, 15, 9);
            g.drawLine(15, 9, 13, 12);
        });
    }

    public static Icon stickyScroll() {
        return of(g -> {
            g.drawRect(2, 2, 13, 5);
            g.drawLine(4, 4, 9, 4);
            g.drawLine(5, 10, 12, 10);
            g.drawLine(5, 12, 10, 12);
            g.drawLine(5, 14, 12, 14);
        });
    }

    public static Icon minimap() {
        return of(g -> {
            g.drawRect(2, 2, 13, 14);
            g.drawLine(5, 5, 12, 5);
            g.drawLine(5, 7, 10, 7);
            g.drawLine(5, 9, 12, 9);
            g.drawLine(5, 11, 9, 11);
            g.drawLine(5, 13, 11, 13);
        });
    }
}
