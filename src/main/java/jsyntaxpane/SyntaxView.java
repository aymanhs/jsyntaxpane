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
package jsyntaxpane;

import java.awt.Color;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.geom.Line2D;
import java.util.Map;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.PlainView;
import javax.swing.text.ViewFactory;
import jsyntaxpane.util.Configuration;

@SuppressWarnings("deprecation") // int-based PlainView API still has to be honoured
public class SyntaxView extends PlainView {

    public static final String PROPERTY_RIGHT_MARGIN_COLOR = "RightMarginColor";
    public static final String PROPERTY_RIGHT_MARGIN_COLUMN = "RightMarginColumn";
    public static final String PROPERTY_SINGLE_COLOR_SELECT = "SingleColorSelect";
    private final boolean singleColorSelect;
    private final int rightMarginColumn;
    private final Color rightMarginColor;
    private final Configuration config;
    private SyntaxStyles lightStyles;
    private SyntaxStyles darkStyles;
    private int stylesVersion = SyntaxStyles.version();
    private final SyntaxStyle[] lightRainbow;
    private final SyntaxStyle[] darkRainbow;
    private final boolean legacyUnselectedOverride;

    /**
     * Construct a new view using the given configuration and prefix given
     * 
     * @param element
     * @param config
     */
    public SyntaxView(Element element, Configuration config) {
        super(element);
        singleColorSelect = config.getBoolean(PROPERTY_SINGLE_COLOR_SELECT, false);
        rightMarginColor = new Color(config.getInteger(PROPERTY_RIGHT_MARGIN_COLOR,
                0xFF7777));
        rightMarginColumn = config.getInteger(PROPERTY_RIGHT_MARGIN_COLUMN,
                0);
        this.config = config;
        lightStyles = SyntaxStyles.read(config, false);
        darkStyles = SyntaxStyles.read(config, true);
        lightRainbow = TokenPainter.rainbow(config, false, element.getDocument());
        darkRainbow = TokenPainter.rainbow(config, true, element.getDocument());
        legacyUnselectedOverride = hasLegacyUnselectedOverride(getClass());
    }

    /**
     * The styles to use depend on the editor's current background, so that
     * switching Look and Feel needs no reinstalling of the kit.
     */
    private SyntaxStyle[] currentRainbow() {
        Container c = getContainer();
        return (c != null && SyntaxStyles.isDark(c.getBackground())) ? darkRainbow : lightRainbow;
    }

    private SyntaxStyles currentStyles() {
        if (stylesVersion != SyntaxStyles.version()) { // a theme was applied: read the colours again
            stylesVersion = SyntaxStyles.version();
            lightStyles = SyntaxStyles.read(config, false);
            darkStyles = SyntaxStyles.read(config, true);
        }
        Container c = getContainer();
        return (c != null && SyntaxStyles.isDark(c.getBackground())) ? darkStyles : lightStyles;
    }

    @Override
    protected int drawUnselectedText(Graphics graphics, int x, int y, int p0,
            int p1) {
        return (int) drawUnselectedText((Graphics2D) graphics, (float) x, (float) y, p0, p1);
    }

    @Override
    protected float drawUnselectedText(Graphics2D graphics, float x, float y, int p0,
            int p1) {
        if (rightMarginColumn > 0) {
            drawRightMargin(graphics, y);
        }
        return TokenPainter.paint(graphics, x, y, p0, p1, (SyntaxDocument) getDocument(),
                getLineBuffer(), this, currentStyles(), currentRainbow());
    }

    @Override
    protected int drawSelectedText(Graphics graphics, int x, int y, int p0, int p1)
            throws BadLocationException {
        if (singleColorSelect) {
            if (rightMarginColumn > 0) {
                drawRightMargin((Graphics2D) graphics, y);
            }
            return super.drawSelectedText(graphics, x, y, p0, p1);
        }
        return drawUnselectedText(graphics, x, y, p0, p1);
    }

    @Override
    protected float drawSelectedText(Graphics2D graphics, float x, float y, int p0, int p1)
            throws BadLocationException {
        if (singleColorSelect) {
            if (rightMarginColumn > 0) {
                drawRightMargin(graphics, y);
            }
            return super.drawSelectedText(graphics, x, y, p0, p1);
        }
        if (legacyUnselectedOverride) {
            return drawUnselectedText((Graphics) graphics, (int) x, (int) y, p0, p1);
        }
        return drawUnselectedText(graphics, x, y, p0, p1);
    }

    private void drawRightMargin(Graphics2D graphics, float y) {
        int x = rightMarginColumn * graphics.getFontMetrics().charWidth('m');
        int height = graphics.getFontMetrics().getHeight();
        graphics.setColor(rightMarginColor);
        graphics.draw(new Line2D.Float(x, y, x, y - height));
    }

    private static boolean hasLegacyUnselectedOverride(Class<?> viewClass) {
        // Match PlainView's dispatch when a subclass overrides the older signature.
        for (Class<?> type = viewClass; type != SyntaxView.class; type = type.getSuperclass()) {
            try {
                type.getDeclaredMethod("drawUnselectedText", Graphics2D.class,
                        float.class, float.class, int.class, int.class);
                return false;
            } catch (NoSuchMethodException ex) {
                try {
                    type.getDeclaredMethod("drawUnselectedText", Graphics.class,
                            int.class, int.class, int.class, int.class);
                    return true;
                } catch (NoSuchMethodException ignored) {
                    // Check the next superclass.
                }
            }
        }
        return false;
    }

    /**
     * Sets the Rendering Hints o nthe Graphics.  This is used so that
     * any painters can set the Rendering Hits to match the view.
     * @param g2d
     */
    public static void setRenderingHits(Graphics2D g2d) {
        g2d.addRenderingHints(sysHints);
    }

    @Override
    protected void updateDamage(javax.swing.event.DocumentEvent changes,
            Shape a,
            ViewFactory f) {
        super.updateDamage(changes, a, f);
        java.awt.Component host = getContainer();
        host.repaint();
    }
    /**
     * The values for the string key for Text Anti-Aliasing
     */
    private static RenderingHints sysHints;

    static {
        // Baseline: Graphics2D text is NOT anti-aliased unless asked, and the desktop hints
        // below are missing on some platforms (WSLg, remote desktops), which gave pixelated text.
        sysHints = new RenderingHints(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        try {
            Toolkit toolkit = Toolkit.getDefaultToolkit();
            @SuppressWarnings("unchecked")
            Map<RenderingHints.Key,?> map = (Map<RenderingHints.Key,?>)
                    toolkit.getDesktopProperty("awt.font.desktophints");
            if (map != null) {
                sysHints.putAll(map);
            }
        } catch (Throwable t) {
        }
    }
}
