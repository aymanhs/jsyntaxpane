package jsyntaxpane;

import java.awt.Container;
import java.awt.Graphics2D;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.WrappedPlainView;

/**
 * Word-wrapping variant of {@link SyntaxView}. Lines wrap at word boundaries
 * to the width of the editor; enable with the {@code WordWrap} configuration
 * key or {@link DefaultSyntaxKit#setWordWrap}.
 */
public class WrappedSyntaxView extends WrappedPlainView {

    private final jsyntaxpane.util.Configuration config;
    private SyntaxStyles lightStyles;
    private SyntaxStyles darkStyles;
    private int stylesVersion = SyntaxStyles.version();
    private final SyntaxStyle[] lightRainbow;
    private final SyntaxStyle[] darkRainbow;

    public WrappedSyntaxView(Element element, jsyntaxpane.util.Configuration config) {
        super(element, true);
        this.config = config;
        lightStyles = SyntaxStyles.read(config, false);
        darkStyles = SyntaxStyles.read(config, true);
        lightRainbow = TokenPainter.rainbow(config, false, element.getDocument());
        darkRainbow = TokenPainter.rainbow(config, true, element.getDocument());
    }

    private SyntaxStyle[] currentRainbow() {
        Container c = getContainer();
        return (c != null && SyntaxStyles.isDark(c.getBackground())) ? darkRainbow : lightRainbow;
    }

    /** Without this the editor never gets narrower than its current width, so the scroll pane cannot make it wrap. */
    @Override
    public float getMinimumSpan(int axis) {
        return axis == javax.swing.text.View.X_AXIS ? 1f : super.getMinimumSpan(axis);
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
    protected float drawUnselectedText(Graphics2D g, float x, float y, int p0, int p1)
            throws BadLocationException {
        return TokenPainter.paint(g, x, y, p0, p1, (SyntaxDocument) getDocument(),
                getLineBuffer(), this, currentStyles(), currentRainbow());
    }

    @Override
    protected float drawSelectedText(Graphics2D g, float x, float y, int p0, int p1)
            throws BadLocationException {
        return drawUnselectedText(g, x, y, p0, p1);
    }
}
