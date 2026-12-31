/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 * Copyright 2013-2014 Hanns Holger Rutz.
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
package jsyntaxpane.components;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import javax.swing.BorderFactory;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.SyntaxView;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.gui.GotoLineDialog;
import jsyntaxpane.util.Configuration;

/**
 * This class will display line numbers for a related text component. The text
 * component must use the same line height for each line. 
 *
 * This class was designed to be used as a component added to the row header
 * of a JScrollPane.
 *
 * Original code from http://tips4java.wordpress.com/2009/05/23/text-component-line-number/
 *
 * @author Rob Camick
 *
 * Revised for jsyntaxpane
 * 
 * @author Ayman Al-Sairafi, Hanns Holger Rutz
 */
public class LineNumbersRuler extends JPanel
	implements CaretListener, DocumentListener, PropertyChangeListener, SyntaxComponent {

	public static final String PROPERTY_BACKGROUND = "LineNumbers.Background";
	public static final String PROPERTY_FOREGROUND = "LineNumbers.Foreground";
	public static final String PROPERTY_CURRENT_BACK = "LineNumbers.CurrentBack";
	public static final String PROPERTY_LEFT_MARGIN = "LineNumbers.LeftMargin";
	public static final String PROPERTY_RIGHT_MARGIN = "LineNumbers.RightMargin";
	public static final String PROPERTY_Y_OFFSET = "LineNumbers.YOFFset";
	public static final int DEFAULT_R_MARGIN = 5;
	public static final int DEFAULT_L_MARGIN = 5;
	private Status status;
	private final static int MAX_HEIGHT = Integer.MAX_VALUE - 1000000;
	private static final int MARKER_LANE_WIDTH = 18;
	private static final int FOLD_LANE_WIDTH = 14;
	private jsyntaxpane.fold.FoldModel watchedFolds;
	private final ChangeListener foldListener = e -> {
		repaint();
	};
	//  Text component this TextTextLineNumber component is in sync with
	private JEditorPane editor;
	private int minimumDisplayDigits = 2;
	//  Keep history information to reduce the number of times the component
	//  needs to be repainted
	private int lastDigits;
	private int lastHeight;
	private int lastLine;
	private MouseListener mouseListener = null;
	private GutterMarkers markers;
	private final java.awt.event.ComponentListener resizeListener = new java.awt.event.ComponentAdapter() {
		@Override
		public void componentResized(java.awt.event.ComponentEvent e) {
			repaint();
		}
	};
	private final ChangeListener markerListener = e -> repaint();
	// The formatting to use for displaying numbers.  Use in String.format(numbersFormat, line)
	private String numbersFormat = "%3d";

	private Color currentLineColor;
	private Configuration config;
	public static final String PROPERTY_DARK_FOREGROUND = "LineNumbers.DarkForeground";
	public static final String PROPERTY_DARK_BACKGROUND = "LineNumbers.DarkBackground";
	public static final String PROPERTY_DARK_CURRENT_BACK = "LineNumbers.DarkCurrentBack";

	/**
	 * Returns the JScrollPane that contains this EditorPane, or null if no
	 * JScrollPane is the parent of this editor
	 */
	public JScrollPane getScrollPane(JTextComponent editorPane) {
		Container p = editorPane.getParent();
		while (p != null) {
			if (p instanceof JScrollPane scrollPane) {
				return scrollPane;
			}
			p = p.getParent();
		}
		return null;
	}

	@Override
	public void config(Configuration config) {
		this.config = config;
		int right = config.getInteger(PROPERTY_RIGHT_MARGIN, DEFAULT_R_MARGIN);
		int left  = config.getInteger(PROPERTY_LEFT_MARGIN , DEFAULT_L_MARGIN);
		Color foreground = config.getColor(PROPERTY_FOREGROUND, Color.BLACK);
		setForeground(foreground);
		Color back = config.getColor(PROPERTY_BACKGROUND, Color.WHITE);
		setBackground(back);
		setBorder(BorderFactory.createEmptyBorder(0, left, 0, right));
		currentLineColor = config.getColor(PROPERTY_CURRENT_BACK, back);
	}

	@Override
	public void install(final JEditorPane editor) {
		this.editor = editor;
		markers = (GutterMarkers) editor.getClientProperty(GutterMarkers.PROPERTY_KEY);
		if (markers != null) {
			markers.addChangeListener(markerListener);
		}

		setFont(editor.getFont());
		updateColors();

		// setMinimumDisplayDigits(3);
        Insets ein = editor.getInsets();
        if (ein.top != 0 || ein.bottom != 0) {
            Insets curr = getInsets();
            setBorder(BorderFactory.createEmptyBorder(ein.top, curr.left, ein.bottom, curr.right));
        }

		editor.getDocument().addDocumentListener(this);
		editor.addCaretListener(this);
		editor.addPropertyChangeListener(this);
		editor.addComponentListener(resizeListener); // wrapping depends on the width
		JScrollPane sp = getScrollPane(editor);
		if (sp != null) sp.setRowHeaderView(this);
		mouseListener = new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				jsyntaxpane.fold.FoldModel folds = foldModel();
				if (folds != null && e.getX() >= getWidth() - FOLD_LANE_WIDTH && e.getY() >= getInsets().top) {
					int line = lineAt(e.getY());
					if (folds.foldAt(line) != null) {
						folds.toggle(line);
					}
				} else if (markers != null && e.getX() >= 0 && e.getX() < MARKER_LANE_WIDTH) {
					int y = e.getY();
					int line = (editor.getWidth() > 0 ? lineAt(y)
						: (y - getInsets().top) / getFontMetrics(getFont()).getHeight()) + 1;
					if (y >= getInsets().top && line <= ActionUtils.getLineCount(editor)) {
						markers.clicked(line, e);
					}
				} else {
					GotoLineDialog.showForEditor(editor);
				}
			}
		};
		addMouseListener(mouseListener);
        setPreferredWidth(false);    // required for toggle-lines to correctly repaint
		status = Status.INSTALLING;
	}

	private void updateColors() {
		if (SyntaxStyles.isDark(editor.getBackground())) {
			Color bg = editor.getBackground();
			Color fg = editor.getForeground();
			setBackground(config.getColor(PROPERTY_DARK_BACKGROUND, SyntaxStyles.blend(bg, fg, 0.08f)));
			setForeground(config.getColor(PROPERTY_DARK_FOREGROUND, SyntaxStyles.blend(fg, bg, 0.45f)));
			currentLineColor = config.getColor(PROPERTY_DARK_CURRENT_BACK, SyntaxStyles.blend(bg, fg, 0.16f));
		} else {
			Color back = config.getColor(PROPERTY_BACKGROUND, Color.WHITE);
			setBackground(back);
			setForeground(config.getColor(PROPERTY_FOREGROUND, Color.BLACK));
			currentLineColor = config.getColor(PROPERTY_CURRENT_BACK, back);
		}
		repaint();
	}

	@Override
	public void deinstall(JEditorPane editor) {
		removeMouseListener(mouseListener);
		if (markers != null) {
			markers.removeChangeListener(markerListener);
			markers = null;
		}
		status = Status.DEINSTALLING;
		editor.getDocument().removeDocumentListener(this);
		editor.removeCaretListener(this);
		editor.removePropertyChangeListener(this);
		editor.removeComponentListener(resizeListener);
		if (watchedFolds != null) {
			watchedFolds.removeChangeListener(foldListener);
			watchedFolds = null;
		}
		JScrollPane sp = getScrollPane(editor);
		if (sp != null) {
			sp.setRowHeaderView(null);
		}
	}

	/**
	 *  Gets the minimum display digits
	 *
	 *  @return the minimum display digits
	 */
	public int getMinimumDisplayDigits() {
		return minimumDisplayDigits;
	}

	/**
	 *  Specify the minimum number of digits used to calculate the preferred
	 *  width of the component. Default is 3.
	 *
	 *  @param minimumDisplayDigits  the number digits used in the preferred
	 *                               width calculation
	 */
	public void setMinimumDisplayDigits(int minimumDisplayDigits) {
		this.minimumDisplayDigits = minimumDisplayDigits;
		setPreferredWidth(false);
	}

	/**
	 *  Calculate the width needed to display the maximum line number
	 */
	private void setPreferredWidth(boolean force) {
		int lines  = ActionUtils.getLineCount(editor);
		int digits = Math.max(String.valueOf(lines).length(), minimumDisplayDigits);

		//  Update sizes when number of digits in the line number changes

		if (force || lastDigits != digits) {
			lastDigits = digits;
			numbersFormat = "%" + digits + "d";
			FontMetrics fontMetrics = getFontMetrics(getFont());
			int width = fontMetrics.charWidth('0') * digits;
			Insets insets = getInsets();
			int preferredWidth = insets.left + insets.right + width
				+ (markers == null ? 0 : MARKER_LANE_WIDTH) + foldLaneWidth();

			Dimension d = getPreferredSize();
			d.setSize(preferredWidth, MAX_HEIGHT);
			setPreferredSize(d);
			setSize(d);
		}
	}

	/** Width of the lane for the fold markers: the grammar has folding and the editor shows folds. */
	private int foldLaneWidth() {
		return editor != null && editor.getDocument() instanceof SyntaxDocument d && d.getFoldSpec() != null
			? FOLD_LANE_WIDTH : 0;
	}

	/** The fold model if the editor folds, and this ruler listens to it. */
	private jsyntaxpane.fold.FoldModel foldModel() {
		jsyntaxpane.fold.FoldModel m = jsyntaxpane.FoldingSyntaxView.modelOf(editor);
		if (m != watchedFolds) {
			if (watchedFolds != null) {
				watchedFolds.removeChangeListener(foldListener);
			}
			watchedFolds = m;
			if (m != null) {
				m.addChangeListener(foldListener);
			}
		}
		return m;
	}

	/** Logical (0 based) line shown at editor y, wrapped rows included. */
	private int lineAt(int y) {
		Element root = editor.getDocument().getDefaultRootElement();
		return root.getElementIndex(editor.viewToModel2D(new java.awt.geom.Point2D.Double(0, y)));
	}

	/**
	 *  Draw the line numbers
	 */
	@Override
	public void paintComponent(Graphics g) {
		super.paintComponent(g);

		FontMetrics fontMetrics = getFontMetrics(getFont());
		Insets insets = getInsets();
		int currentLine = -1;
		try {
			currentLine = ActionUtils.getLineNumber(editor, editor.getCaretPosition());
		} catch (BadLocationException ex) {
			// this won't happen, even if it does, we can ignore it and we will not have
			// a current line to worry about...
		}

		int lh = fontMetrics.getHeight();
		int maxLines = ActionUtils.getLineCount(editor);
		SyntaxView.setRenderingHits((Graphics2D) g);

        Rectangle clip = g.getClip().getBounds();
		Element root = editor.getDocument().getDefaultRootElement();
		// rows may be wrapped, so map y -> logical line through the view
		boolean laidOut = editor.getWidth() > 0;
		int topLine = laidOut ? lineAt(Math.max(0, clip.y)) : (int) (clip.getY() / lh);
		int bottomLine = Math.min(maxLines, laidOut ? lineAt(clip.y + clip.height) + 1
			: (int) (clip.getHeight() + lh - 1) / lh + topLine + 1);
		java.util.Map<Integer, GutterMarkers.Marker> lineMarkers = markers == null
			? java.util.Collections.emptyMap() : markers.getMarkers();
		
		jsyntaxpane.fold.FoldModel folds = foldModel();
		for (int line = topLine; line < bottomLine; line++) {
			if (folds != null && folds.isHidden(line)) {
				continue;
			}
			String lineNumber = String.format(numbersFormat, line + 1);
			int y = line * lh + insets.top;
			if (laidOut) {
				try {
					java.awt.geom.Rectangle2D r = editor.modelToView2D(root.getElement(line).getStartOffset());
					if (r == null) {
						continue;
					}
					y = (int) r.getY();
				} catch (BadLocationException ex) {
					continue;
				}
			}
            int yt = y + fontMetrics.getAscent();
			if (line == currentLine) {
				g.setColor(currentLineColor);
				g.fillRect(0, y, getWidth(), lh);
				g.setColor(getForeground());
				g.drawString(lineNumber, insets.left + (markers == null ? 0 : MARKER_LANE_WIDTH), yt);
			} else {
				g.setColor(getForeground());
				g.drawString(lineNumber, insets.left + (markers == null ? 0 : MARKER_LANE_WIDTH), yt);
			}
			if (folds != null) {
				paintFoldMarker(g, folds, line, y, lh);
			}
			GutterMarkers.Marker marker = lineMarkers.get(line + 1);
			if (marker != null) {
				int size = Math.max(1, Math.min(10, lh - 4));
				int x = (MARKER_LANE_WIDTH - size) / 2;
				int markerY = y + (lh - size) / 2;
				g.setColor(marker.getColor());
				if (marker.getShape() == GutterMarkers.Shape.CIRCLE) {
					g.fillOval(x, markerY, size, size);
				} else {
					g.fillRect(x, markerY, size, size);
				}
			}
			if (markers != null) {
				g.setColor(SyntaxStyles.blend(getBackground(), getForeground(), 0.25f));
				g.drawLine(MARKER_LANE_WIDTH - 1, clip.y, MARKER_LANE_WIDTH - 1, clip.y + clip.height - 1);
			}
		}
	}

	/** The triangle of the fold lane: down if the fold on the line is expanded, right if collapsed. */
	private void paintFoldMarker(Graphics g, jsyntaxpane.fold.FoldModel folds, int line, int y, int lh) {
		if (folds.foldAt(line) == null) {
			return;
		}
		boolean collapsed = folds.isCollapsed(line);
		int size = Math.max(5, Math.min(8, lh - 6));
		int x = getWidth() - FOLD_LANE_WIDTH + (FOLD_LANE_WIDTH - size) / 2;
		int top = y + (lh - size) / 2;
		java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
		try {
			g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(SyntaxStyles.blend(getBackground(), getForeground(), collapsed ? 0.9f : 0.5f));
			java.awt.Polygon p = collapsed
				? new java.awt.Polygon(new int[] {x, x + size - 1, x}, new int[] {top, top + size / 2, top + size - 1}, 3)
				: new java.awt.Polygon(new int[] {x, x + size, x + size / 2}, new int[] {top, top, top + size - 1}, 3);
			g2.fillPolygon(p);
		} finally {
			g2.dispose();
		}
	}

//
//  Implement CaretListener interface
//
	@Override
	public void caretUpdate(CaretEvent e) {
		//  Get the line the caret is positioned on

		int caretPosition = editor.getCaretPosition();
		Element root = editor.getDocument().getDefaultRootElement();
		int currentLine = root.getElementIndex(caretPosition);

		//  Need to repaint so the correct line number can be highlighted

		if (lastLine != currentLine) {
			repaint();
			lastLine = currentLine;
		}
	}

//
//  Implement DocumentListener interface
//
	@Override
	public void changedUpdate(DocumentEvent e) {
		documentChanged();
	}

	@Override
	public void insertUpdate(DocumentEvent e) {
		documentChanged();
	}

	@Override
	public void removeUpdate(DocumentEvent e) {
		documentChanged();
	}

	/*
	 *  A document change may affect the number of displayed lines of text.
	 *  Therefore the lines numbers will also change.
	 */
	private void documentChanged() {
		//  Preferred size of the component has not been updated at the time
		//  the DocumentEvent is fired

		SwingUtilities.invokeLater(() -> {
			int preferredHeight = editor.getPreferredSize().height;

			//  Document change has caused a change in the number of lines.
			//  Repaint to reflect the new line numbers

			if (lastHeight != preferredHeight) {
				setPreferredWidth(false);
				repaint();
				lastHeight = preferredHeight;
			}
		});
	}

	/**
	 * Implement PropertyChangeListener interface
	 */
	@Override
	public void propertyChange(PropertyChangeEvent evt) {
        String prop = evt.getPropertyName();
		if (prop.equals(GutterMarkers.PROPERTY_KEY)) {
			if (markers != null) {
				markers.removeChangeListener(markerListener);
			}
			markers = (GutterMarkers) evt.getNewValue();
			if (markers != null) {
				markers.addChangeListener(markerListener);
			}
			setPreferredWidth(true);
			revalidate();
			repaint();
		} else if (prop.equals("document")) {
			if (evt.getOldValue() instanceof SyntaxDocument oldDocument) {
				oldDocument.removeDocumentListener(this);
			}
			if (evt.getNewValue() instanceof SyntaxDocument newDocument && status.equals(Status.INSTALLING)) {
				newDocument.addDocumentListener(this);
				setPreferredWidth(true);
				repaint();
			}
		} else if (prop.equals("background") || prop.equals("foreground")) {
			updateColors();
		} else if (prop.equals("font") && evt.getNewValue() instanceof Font font) {
            setFont(font);
			setPreferredWidth(true);
		}
        // changes of the "insets" are not tracked
	}
}
