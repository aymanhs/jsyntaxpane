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
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.swing.text.Segment;
import javax.swing.text.TabExpander;
import jsyntaxpane.util.Configuration;
import jsyntaxpane.util.JarServiceProvider;

/**
 * The Styles to use for each TokenType.  The defaults are created here, and
 * then the resource META-INF/services/syntaxstyles.properties is read and
 * merged.  You can also pass a properties instance and merge your prefered
 * styles into the default styles.
 *
 * Text is drawn by forwarding the drawText request to the SyntaxStyle for the
 * that matches the given TokenType
 * 
 * @author Ayman Al-Sairafi
 */
public class SyntaxStyles {

    public static final Pattern STYLE_PATTERN = Pattern.compile("Style\\.(\\w+)");
    /** Styles used instead of the normal ones when the editor has a dark background */
    public static final Pattern DARK_STYLE_PATTERN = Pattern.compile("DarkStyle\\.(\\w+)");
    private static final Pattern KIND_STYLE_PATTERN = Pattern.compile("Style\\.(\\w+)\\.(-?\\d+)");
    private static final Pattern DARK_KIND_STYLE_PATTERN = Pattern.compile("DarkStyle\\.(\\w+)\\.(-?\\d+)");

    /**
     * Returns true if the given background color is dark, meaning light text
     * should be drawn on it.
     */
    public static boolean isDark(Color background) {
        if (background == null) {
            return false;
        }
        double luma = 0.299 * background.getRed() + 0.587 * background.getGreen()
                + 0.114 * background.getBlue();
        return luma < 128;
    }

    /**
     * Returns the color that is the fraction t (0..1) of the way from a to b.
     */
    public static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /**
     * You can call the mergeStyles method with a Properties file to customize
     * the existing styles.  Any existing styles will be overwritten by the
     * styles you provide.
     */
    public void mergeStyles(Properties styles) {
        for (Map.Entry<Object, Object> e : styles.entrySet()) {
            String tokenType = e.getKey().toString();
            String style = e.getValue().toString();
            try {
                SyntaxStyle tokenStyle = new SyntaxStyle(style);
                int separator = tokenType.indexOf('.');
                if (separator < 0) {
                    put(TokenType.valueOf(tokenType), tokenStyle);
                } else {
                    TokenType type = TokenType.valueOf(tokenType.substring(0, separator));
                    put(type, Short.parseShort(tokenType.substring(separator + 1)), tokenStyle);
                }
            } catch (IllegalArgumentException ex) {
                LOG.warning("illegal token type or style for: " + tokenType);
            }
        }
    }
    Map<TokenType, SyntaxStyle> styles;
    private Map<TokenType, Map<Short, SyntaxStyle>> kindStyles;
    private static SyntaxStyles instance = createInstance();
    private static final Logger LOG = Logger.getLogger(SyntaxStyles.class.getName());
    private static SyntaxStyle DEFAULT_STYLE = new SyntaxStyle(Color.BLACK, Font.PLAIN);

    private SyntaxStyles() {}

    private static volatile int version;
    private static final java.util.List<Runnable> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Changes whenever the token colours of the configuration were replaced (a theme was applied). A view that
     * keeps styles it read from the configuration reads them again when this differs from what it saw.
     */
    public static int version() {
        return version;
    }

    /** Called (on the event dispatch thread) after the colours changed; {@link #removeChangeListener} when done. */
    public static void addChangeListener(Runnable listener) {
        LISTENERS.add(listener);
    }

    public static void removeChangeListener(Runnable listener) {
        LISTENERS.remove(listener);
    }

    /** Announces that the colours of the configuration changed: bumps the version, tells the listeners on the EDT. */
    public static void changed() {
        version++;
        Runnable notify = () -> LISTENERS.forEach(Runnable::run);
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            notify.run();
        } else {
            javax.swing.SwingUtilities.invokeLater(notify);
        }
    }

    /**
     * Creates default styles
     */
    private static SyntaxStyles createInstance() {
        SyntaxStyles syntaxstyles = new SyntaxStyles();
        Properties styles = JarServiceProvider.readProperties(SyntaxStyles.class);
        syntaxstyles.mergeStyles(styles);
        return syntaxstyles;
    }

    /**
     * Returns the default singleton
     */
    public static SyntaxStyles getInstance() {
        return instance;
    }

    public static SyntaxStyles read(Configuration config) {
        return read(config, false);
    }

    /**
     * Reads the styles from the configuration.  If dark is true, then the
     * DarkStyle.TYPE entries are applied on top of the Style.TYPE ones, so
     * that token types without a dark style keep their normal style.
     */
    public static SyntaxStyles read(Configuration config, boolean dark) {
        SyntaxStyles ss = createInstance();
        ss.readStyles(config, STYLE_PATTERN);
        ss.readKindStyles(config, KIND_STYLE_PATTERN);
        if (dark) {
            ss.readStyles(config, DARK_STYLE_PATTERN);
            ss.readKindStyles(config, DARK_KIND_STYLE_PATTERN);
        }
        return ss;
    }

    private void readStyles(Configuration config, Pattern pattern) {
        for (Configuration.StringKeyMatcher m : config.getKeys(pattern)) {
            String type = m.group1;
            try {
                put(TokenType.valueOf(type), new SyntaxStyle(m.value));
            } catch (IllegalArgumentException e) {
                LOG.warning(String.format("Invalid Token Type [%s] for Style of ", type));
            }
        }
    }

    private void readKindStyles(Configuration config, Pattern pattern) {
        for (Configuration.StringKeyMatcher m : config.getKeys(pattern)) {
            try {
                put(TokenType.valueOf(m.group1), Short.parseShort(m.matcher.group(2)), new SyntaxStyle(m.value));
            } catch (IllegalArgumentException e) {
                LOG.warning("Invalid token subtype or style for: " + m.key);
            }
        }
    }

    public void put(TokenType type, SyntaxStyle style) {
        if (styles == null) {
            styles = new HashMap<TokenType, SyntaxStyle>();
        }
        styles.put(type, style);
    }

    /**
     * Adds a style for a nonzero, language-specific token kind.
     * Kind zero uses the base type's style.
     */
    public void put(TokenType type, short kind, SyntaxStyle style) {
        if (kind == 0) {
            throw new IllegalArgumentException("kind zero uses the base type's style");
        }
        if (kindStyles == null) {
            kindStyles = new HashMap<>();
        }
        kindStyles.computeIfAbsent(type, ignored -> new HashMap<>()).put(kind, style);
    }

    /**
     * Returns the style for the given TokenType
     */
    public SyntaxStyle getStyle(TokenType type) {
        if (styles != null && styles.containsKey(type)) {
            return styles.get(type);
        } else if (type == TokenType.FUNCTION || type == TokenType.CONSTANT) {
            // themes written before these existed colour them as identifiers
            return getStyle(TokenType.IDENTIFIER);
        } else if (styles != null && styles.containsKey(TokenType.DEFAULT)) {
            // unstyled types look like default text, also on dark backgrounds
            return styles.get(TokenType.DEFAULT);
        } else {
            return DEFAULT_STYLE;
        }
    }

    /**
     * Returns the kind's style, falling back to the base type when unspecified.
     */
    public SyntaxStyle getStyle(TokenType type, short kind) {
        if (kind != 0 && kindStyles != null) {
            Map<Short, SyntaxStyle> byKind = kindStyles.get(type);
            if (byKind != null) {
                SyntaxStyle style = byKind.get(kind);
                if (style != null) {
                    return style;
                }
            }
        }
        return getStyle(type);
    }

    /**
     * Draws the given Token.  This will simply find the proper SyntaxStyle for
     * the TokenType and then asks the proper Style to draw the text of the
     * Token.
     */
    public int drawText(Segment segment, int x, int y,
            Graphics graphics, TabExpander e, Token token) {
        SyntaxStyle s = getStyle(token.type(), token.kind());
        return s.drawText(segment, x, y, graphics, e, token.start());
    }

    /**
     * Draws the token using floating-point coordinates.
     */
    public float drawText2D(Segment segment, float x, float y,
            Graphics2D graphics, TabExpander e, Token token) {
        return getStyle(token.type(), token.kind()).drawText2D(segment, x, y, graphics, e, token.start());
    }
}
