package jsyntaxpane;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.Iterator;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import javax.swing.text.TabExpander;

/** Draws a run of document text in token colors; shared by the plain and wrapping views. */
final class TokenPainter {

    private static final Logger log = Logger.getLogger(TokenPainter.class.getName());

    private TokenPainter() {
    }

    /** Draws [p0, p1) at (x, y) and returns the x where drawing ended. */
    static float paint(Graphics2D graphics, float x, float y, int p0, int p1,
            SyntaxDocument doc, Segment segment, TabExpander tabs, SyntaxStyles styles) {
        return paint(graphics, x, y, p0, p1, doc, segment, tabs, styles, null);
    }

    /** Colors for nested brackets, innermost last; null styles array means off. */
    static SyntaxStyle[] rainbow(jsyntaxpane.util.Configuration config, boolean dark, javax.swing.text.Document doc) {
        Object override = doc.getProperty(DefaultSyntaxKit.PROPERTY_RAINBOW);
        boolean on = override instanceof Boolean b ? b : config.getBoolean("RainbowBrackets", true);
        if (!on) {
            return null;
        }
        String list = dark
                ? config.getString("RainbowBrackets.DarkColors", "0xffd700, 0xda70d6, 0x4fc1ff")
                : config.getString("RainbowBrackets.Colors", "0xb8860b, 0xaa22aa, 0x0070d0");
        String[] parts = list.split("\\s*,\\s*");
        SyntaxStyle[] out = new SyntaxStyle[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = new SyntaxStyle(parts[i] + ", 0");
        }
        return out;
    }

    static float paint(Graphics2D graphics, float x, float y, int p0, int p1,
            SyntaxDocument doc, Segment segment, TabExpander tabs, SyntaxStyles styles,
            SyntaxStyle[] rainbow) {
        SyntaxView.setRenderingHits(graphics);
        SyntaxStyle defaultStyle = styles.getStyle(TokenType.DEFAULT);
        Font saveFont = graphics.getFont();
        Color saveColor = graphics.getColor();
        try {
            Iterator<Token> i = doc.getPaintTokens(p0, p1);
            int start = p0;
            while (i.hasNext()) {
                Token t = i.next();
                // gap between tokens (spaces are not tokens): default style
                if (start < t.start()) {
                    doc.getText(start, t.start() - start, segment);
                    x = defaultStyle.drawText2D(segment, x, y, graphics, tabs, start);
                }
                int l = t.length();
                int s = t.start();
                if (s < p0) {
                    l -= (p0 - s);
                    s = p0;
                }
                if (s + l > p1) {
                    l = p1 - s;
                }
                doc.getText(s, l, segment);
                if (rainbow != null && t.pairValue() != 0 && t.type() == TokenType.OPERATOR) {
                    x = rainbow[doc.getBracketDepth(t) % rainbow.length]
                            .drawText2D(segment, x, y, graphics, tabs, t.start());
                } else {
                    x = styles.drawText2D(segment, x, y, graphics, tabs, t);
                }
                start = t.end();
            }
            if (start < p1) {
                doc.getText(start, p1 - start, segment);
                x = defaultStyle.drawText2D(segment, x, y, graphics, tabs, start);
            }
        } catch (BadLocationException ex) {
            log.log(Level.SEVERE, "Requested: " + ex.offsetRequested(), ex);
        } finally {
            graphics.setFont(saveFont);
            graphics.setColor(saveColor);
        }
        return x;
    }
}
