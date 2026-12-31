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

import java.awt.event.ItemEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;
import com.formdev.flatlaf.FlatLightLaf;
import javax.swing.DefaultComboBoxModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.EditorKit;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.CaretMonitor;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.components.GutterMarkers.Marker;
import jsyntaxpane.components.GutterMarkers.Shape;
import jsyntaxpane.util.DemoSettings;
import jsyntaxpane.util.DemoWindowState;

public class SyntaxTester extends javax.swing.JFrame {

	private static final Logger LOG = Logger.getLogger(SyntaxTester.class.getName());
	private final DemoSettings settings;

	private static final Marker BOOKMARK = new Marker(Shape.CIRCLE, new java.awt.Color(0x2674c4));
	private static final Marker OTHER_MARKER = new Marker(Shape.SQUARE, new java.awt.Color(0xd57012));
	private GutterMarkers bookmarks;
	private JLabel bookmarkLabel;
	private JButton previousBookmark;
	private JButton nextBookmark;
	private JButton clearBookmarks;
	private javax.swing.JToggleButton useTabsToggle;
	private javax.swing.JToggleButton wrapToggle;
	private javax.swing.JToggleButton rainbowToggle;
	private JButton keysButton;
	private CaretMonitor caretMonitor;
	private JButton grammarButton;
	private GrammarPlayground playground;
	private TesterInspector inspector;
	private javax.swing.JSplitPane inspectorSplit;
	private javax.swing.JToggleButton inspectorToggle;
	private JLabel previewLabel;
	private Lexer originalLexer;
	private EditorKit originalKit;
	private jsyntaxpane.lexers.RuleLexer.Definition previewDefinition;
	private javax.swing.JToggleButton outlineButton;
	private javax.swing.JToggleButton breadcrumbsButton;
	private javax.swing.JToggleButton minimapButton;
	private javax.swing.JToggleButton stickyButton;

	/** A toolbar toggle that docks or removes one of the editor's components. */
	private javax.swing.JToggleButton componentToggle(javax.swing.Icon icon, String component) {
		javax.swing.JToggleButton b = new javax.swing.JToggleButton(icon);
		b.setName(component);
		b.setFocusable(false);
		b.putClientProperty("component", component);
		restoreComponent(b);
		b.addActionListener(e -> {
			if (jEdtTest.getEditorKit() instanceof DefaultSyntaxKit kit) {
				boolean selected = kit.toggleComponent(jEdtTest, component);
				b.setSelected(selected);
				if (settings != null) settings.put("component." + component, selected);
			}
		});
		return b;
	}

	private void restoreComponent(javax.swing.JToggleButton button) {
		if (button == null || !(jEdtTest.getEditorKit() instanceof DefaultSyntaxKit kit)) return;
		String component = (String) button.getClientProperty("component");
		boolean installed = kit.isComponentInstalled(jEdtTest, component);
		if (settings != null && settings.get("component." + component) != null) {
			boolean wanted = settings.getBoolean("component." + component, installed);
			if (wanted != installed) installed = kit.toggleComponent(jEdtTest, component);
		}
		button.setSelected(installed);
	}

	private void bindToolbarComponentActions(DefaultSyntaxKit kit) {
		if (settings == null) return;
		settings.restoreActionComponents(jEdtTest);
		Object[] keys = jEdtTest.getActionMap().allKeys();
		if (keys == null) return;
		for (java.awt.Component item : jToolBar1.getComponents()) {
			if (!(item instanceof JButton button)
					|| !(button.getAction() instanceof jsyntaxpane.actions.ToggleComponentAction action)) continue;
			for (Object key : keys) {
				if (!(key instanceof String name) || jEdtTest.getActionMap().get(key) != action) continue;
				String component = kit.getConfig().getString("Action." + name + ".Component");
				if (component != null) {
					action.putValue(javax.swing.Action.SELECTED_KEY, kit.isComponentInstalled(jEdtTest, component));
					action.addPropertyChangeListener(e -> {
						if (javax.swing.Action.SELECTED_KEY.equals(e.getPropertyName())) {
							settings.put("component." + component, Boolean.TRUE.equals(e.getNewValue()));
						}
					});
				}
				break;
			}
		}
	}

	/** The button that opens the live grammar editor for the current language. */
	private JButton grammarButton() {
		if (grammarButton == null) {
			grammarButton = new JButton(ToolIcons.grammar());
			grammarButton.setName("grammarButton");
			grammarButton.setFocusable(false);
			grammarButton.setToolTipText("Edit the grammar of this language, or write a new one, and see changes live");
			grammarButton.addActionListener(e -> {
				if (playground == null || !playground.isDisplayable()) {
					if (!(jEdtTest.getDocument() instanceof SyntaxDocument doc)) return;
					originalLexer = doc.lexer;
					originalKit = jEdtTest.getEditorKit();
					jCmbLangs.setEnabled(false);
					try {
						playground = new GrammarPlayground(jEdtTest, (label, definition) -> {
							if (jEdtTest.getDocument() instanceof SyntaxDocument current) {
								String name = originalKit instanceof DefaultSyntaxKit kit && kit.getSyntaxName() != null
										? kit.getSyntaxName() : "playground";
								installPreview(new DefaultSyntaxKit(name, definition), current, definition.newLexer());
								previewDefinition = definition;
								previewLabel.setText("Preview: " + label);
								inspector.invalidateTrace();
							}
						}, () -> {
							if (jEdtTest.getDocument() instanceof SyntaxDocument current && originalLexer != null) {
								installPreview(originalKit, current, originalLexer);
							}
							originalLexer = null;
							originalKit = null;
							previewDefinition = null;
							jCmbLangs.setEnabled(true);
							previewLabel.setText("");
							inspector.invalidateTrace();
						});
					} catch (IOException ex) {
						jCmbLangs.setEnabled(true);
						originalLexer = null;
						originalKit = null;
						javax.swing.JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot open grammar",
								javax.swing.JOptionPane.ERROR_MESSAGE);
						return;
					}
				}
				playground.setVisible(true);
				playground.toFront();
			});
		}
		return grammarButton;
	}

	private void installPreview(EditorKit kit, SyntaxDocument document, Lexer lexer) {
		int dot = jEdtTest.getCaret().getDot();
		int mark = jEdtTest.getCaret().getMark();
		jEdtTest.setEditorKit(kit);
		jEdtTest.setDocument(document);
		document.setLexer(lexer);
		jEdtTest.setCaretPosition(Math.min(mark, document.getLength()));
		jEdtTest.moveCaretPosition(Math.min(dot, document.getLength()));
	}

	/** Creates new form Tester */
	public SyntaxTester() {
		this(null);
	}

	SyntaxTester(DemoSettings settings) {
		this.settings = settings;
		if (settings != null) settings.restoreTheme();
		// this is a test for adding regex lexer.  It wont work unless the
		// JavaRegex.properties is found in the classpath
		// DefaultSyntaxKit.registerContentType("text/aa_regex", "jsyntaxpane.JavaRegexKit");
		initComponents();
		setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
		addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowClosing(java.awt.event.WindowEvent e) {
				if (playground == null || !playground.isDisplayable() || playground.requestClose()) dispose();
			}
		});
		inspector = new TesterInspector(jEdtTest, line -> {
			if (playground != null && playground.isDisplayable()) playground.jumpToRule(line);
		});
		inspectorSplit = new javax.swing.JSplitPane(javax.swing.JSplitPane.VERTICAL_SPLIT, jScrollPane1, inspector);
		inspectorSplit.setResizeWeight(1);
		inspectorSplit.setDividerSize(0);
		inspectorToggle = new javax.swing.JToggleButton(ToolIcons.inspector());
		inspectorToggle.setName("inspectorToggle");
		inspectorToggle.setToolTipText("Show or hide the inspector");
		inspectorToggle.getAccessibleContext().setAccessibleName("Inspector");
		inspectorToggle.addActionListener(e -> {
			boolean show = inspectorToggle.isSelected();
			inspector.setVisible(show);
			inspectorSplit.setDividerSize(show ? 8 : 0);
			if (show) inspectorSplit.setDividerLocation(0.65);
			inspectorSplit.revalidate();
		});
		previewLabel = new JLabel();
		previewLabel.setName("grammarPreview");
		jPanel1.removeAll();
		jPanel1.setLayout(new java.awt.BorderLayout());
		jPanel1.add(inspectorSplit, java.awt.BorderLayout.CENTER);
		JPanel statusPanel = new JPanel(new java.awt.BorderLayout());
		statusPanel.add(lblToken, java.awt.BorderLayout.CENTER);
		statusPanel.add(lblCaretPos, java.awt.BorderLayout.EAST);
		jPanel1.add(statusPanel, java.awt.BorderLayout.SOUTH);
		if (settings != null) settings.bindZoom(jEdtTest);
		jCmbLangs.setName("language");
		jButtonLoadFile.setText(null);
		jButtonLoadFile.setIcon(ToolIcons.folder());
		darkToggle = new javax.swing.JToggleButton(ToolIcons.dark());
		darkToggle.setName("dark");
		darkToggle.setFocusable(false);
		darkToggle.setToolTipText("Toggle a dark editor background");
		darkToggle.addActionListener(new java.awt.event.ActionListener() {
			public void actionPerformed(java.awt.event.ActionEvent evt) {
				setDarkMode(darkToggle.isSelected());
				if (settings != null) settings.put("dark", darkToggle.isSelected());
			}
		});
		java.util.List<String> themeNames = new java.util.ArrayList<>();
		themeNames.add("Default");
		themeNames.addAll(DefaultSyntaxKit.getThemes());
		themeBox = new javax.swing.JComboBox<>(themeNames.toArray(new String[0]));
		themeBox.setName("theme");
		if (DefaultSyntaxKit.getTheme() != null) {
			themeBox.setSelectedItem(DefaultSyntaxKit.getTheme());
		}
		themeBox.setToolTipText("Token colors; a dark theme switches to the dark background, a light one to light");
		themeBox.setFocusable(false);
		themeBox.setMaximumSize(themeBox.getPreferredSize());
		themeBox.addActionListener(e -> {
			String name = themeBox.getSelectedIndex() <= 0 ? null : (String) themeBox.getSelectedItem();
			DefaultSyntaxKit.setTheme(name);   // open editors repaint at once
			Boolean wantDark = DefaultSyntaxKit.isDarkTheme(name);
			if (wantDark != null && wantDark != darkToggle.isSelected()) {
				darkToggle.setSelected(wantDark);
				setDarkMode(wantDark);
			}
			if (settings != null) settings.putAll(Map.of("theme", name == null ? "" : name,
				"dark", Boolean.toString(darkToggle.isSelected())));
		});
		keysButton = new JButton(ToolIcons.keys());
		keysButton.setFocusable(false);
		keysButton.addActionListener(e -> {
			javax.swing.Action keys = jEdtTest.getActionMap().get("show-keys");
			if (keys != null) {
				keys.actionPerformed(new java.awt.event.ActionEvent(jEdtTest, 0, "show-keys"));
			}
		});
		wrapToggle = new javax.swing.JToggleButton(ToolIcons.wrap());
		wrapToggle.setName("wrap");
		wrapToggle.setFocusable(false);
		wrapToggle.setToolTipText("Toggle word wrap");
		wrapToggle.addActionListener(e -> {
			DefaultSyntaxKit.setWordWrap(jEdtTest, wrapToggle.isSelected());
			if (settings != null) settings.put("wrap", wrapToggle.isSelected());
		});
		// a new content type brings a new document: keep the chosen wrap state
		jEdtTest.addPropertyChangeListener("document", e -> {
			SwingUtilities.invokeLater(() -> DefaultSyntaxKit.setWordWrap(jEdtTest, wrapToggle.isSelected()));
		});
		rainbowToggle = new javax.swing.JToggleButton(ToolIcons.rainbow());
		rainbowToggle.setName("rainbow");
		rainbowToggle.setFocusable(false);
		boolean rainbow = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getBoolean("RainbowBrackets", true);
		rainbowToggle.setSelected(settings == null ? rainbow : settings.getBoolean("rainbow", rainbow));
		rainbowToggle.setToolTipText("Color brackets by nesting depth");
		rainbowToggle.addActionListener(e -> {
			DefaultSyntaxKit.setRainbowBrackets(jEdtTest, rainbowToggle.isSelected());
			if (settings != null) settings.put("rainbow", rainbowToggle.isSelected());
		});
		jEdtTest.addPropertyChangeListener("document", e -> {
			SwingUtilities.invokeLater(() -> DefaultSyntaxKit.setRainbowBrackets(jEdtTest, rainbowToggle.isSelected()));
		});
		useTabsToggle = new javax.swing.JToggleButton(ToolIcons.tab());
		useTabsToggle.setToolTipText(ResourceBundle.getBundle("jsyntaxpane/Bundle").getString("SyntaxTester.UseTabs"));
		useTabsToggle.setName("useTabs");
		useTabsToggle.setFocusable(false);
		if (settings != null) useTabsToggle.setSelected(settings.getBoolean("tabs", false));
		useTabsToggle.addActionListener(e -> {
			applyIndentPreference(jEdtTest.getDocument());
			if (settings != null) settings.put("tabs", useTabsToggle.isSelected());
		});
		jEdtTest.addPropertyChangeListener("document", e -> applyIndentPreference((Document) e.getNewValue()));
		applyIndentPreference(jEdtTest.getDocument());
		initBookmarks();
		DefaultComboBoxModel<String> languages = new DefaultComboBoxModel<>(DefaultSyntaxKit.getContentTypes());
		jCmbLangs.setModel(languages);
		// jEdtTest.setContentType(jCmbLangs.getItemAt(0).toString());
		String language = settings == null ? null : settings.get("tester.language");
		if (language != null && java.util.Arrays.asList(DefaultSyntaxKit.getContentTypes()).contains(language)) {
			jCmbLangs.setSelectedItem(language);
		} else {
			if (language != null) LOG.log(Level.WARNING, "Cannot restore demo language {0}", language);
			jCmbLangs.setSelectedItem("text/java");
		}
		jCmbLangs.addActionListener(e -> {
			if (settings != null && jCmbLangs.getSelectedItem() != null) {
				settings.putAll(Map.of("tester.language", (String) jCmbLangs.getSelectedItem()));
			}
		});
		boolean wrap = DefaultSyntaxKit.isWordWrap(jEdtTest);
		wrapToggle.setSelected(settings == null ? wrap : settings.getBoolean("wrap", wrap));
		DefaultSyntaxKit.setWordWrap(jEdtTest, wrapToggle.isSelected());
		DefaultSyntaxKit.setRainbowBrackets(jEdtTest, rainbowToggle.isSelected());
		caretMonitor = new CaretMonitor(jEdtTest, lblCaretPos);
		try {
			// Try to load a relatively big Java file
			loadFile("./src/main/java/jsyntaxpane/lexers/RuleLexer.java");
		} catch (IOException ex) {
			// This happens when not building from source - ignore
		}
		boolean dark = Boolean.TRUE.equals(DefaultSyntaxKit.isDarkTheme(DefaultSyntaxKit.getTheme()));
		if (settings != null) dark = settings.getBoolean("dark", dark);
		if (dark) {
			darkToggle.setSelected(true);
			setDarkMode(true);
		}
		pack();
		if (settings != null) {
			settings.restoreZoom(jEdtTest);
			DemoWindowState.install(this, settings);
		}
	}

	@Override
	public void setVisible(boolean visible) {
		super.setVisible(visible);
		if (visible && caretMonitor == null && jEdtTest != null && lblCaretPos != null) {
			caretMonitor = new CaretMonitor(jEdtTest, lblCaretPos);
		}
	}

	@Override
	public void dispose() {
		if (playground != null && playground.isDisplayable()) playground.dispose();
		if (caretMonitor != null) {
			caretMonitor.close();
			caretMonitor = null;
		}
		super.dispose();
	}

	private void applyIndentPreference(Document document) {
		document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, useTabsToggle.isSelected());
	}

	private void initBookmarks() {
		ResourceBundle bundle = ResourceBundle.getBundle("jsyntaxpane/Bundle");
		bookmarkLabel = new JLabel(bundle.getString("SyntaxTester.Bookmarks"));
		bookmarkLabel.setToolTipText(bundle.getString("SyntaxTester.BookmarksHelp"));
		previousBookmark = new JButton(new ImageIcon(getClass().getResource("/jsyntaxpane/images/small-icons/go-up.png")));
		previousBookmark.setName("previousBookmark");
		previousBookmark.setToolTipText(bundle.getString("SyntaxTester.BookmarksPrevious"));
		previousBookmark.setFocusable(false);
		previousBookmark.addActionListener(e -> navigateBookmark(false));
		nextBookmark = new JButton(new ImageIcon(getClass().getResource("/jsyntaxpane/images/small-icons/go-down.png")));
		nextBookmark.setName("nextBookmark");
		nextBookmark.setToolTipText(bundle.getString("SyntaxTester.BookmarksNext"));
		nextBookmark.setFocusable(false);
		nextBookmark.addActionListener(e -> navigateBookmark(true));
		clearBookmarks = new JButton(bundle.getString("SyntaxTester.BookmarksClear"));
		clearBookmarks.setName("clearBookmarks");
		clearBookmarks.setFocusable(false);
		clearBookmarks.addActionListener(e -> bookmarks.clear());
		bookmarks = GutterMarkers.get(jEdtTest);
		bookmarks.addClickListener((line, event) -> {
			Marker marker;
			if (event.getButton() == MouseEvent.BUTTON1) {
				marker = BOOKMARK;
			} else if (event.getButton() == MouseEvent.BUTTON3) {
				marker = OTHER_MARKER;
			} else {
				return;
			}
			Marker current = bookmarks.getMarkers().get(line);
			if (current != null && current.getShape() == marker.getShape()) {
				bookmarks.removeMarker(line);
			} else {
				bookmarks.setMarker(line, marker);
			}
		});
		bookmarks.addChangeListener(e -> updateBookmarkButtons());
		updateBookmarkButtons();
		JToolBar bookmarkToolbar = new JToolBar();
		bookmarkToolbar.setFloatable(false);
		bookmarkToolbar.add(bookmarkLabel);
		bookmarkToolbar.add(previousBookmark);
		bookmarkToolbar.add(nextBookmark);
		bookmarkToolbar.add(clearBookmarks);
		bookmarkToolbar.addSeparator();
		bookmarkToolbar.add(jCmbLangs);
		bookmarkToolbar.add(inspectorToggle);
		bookmarkToolbar.add(previewLabel);
		JPanel toolbars = new JPanel(new java.awt.BorderLayout());
		toolbars.add(jToolBar1, java.awt.BorderLayout.NORTH);
		toolbars.add(bookmarkToolbar, java.awt.BorderLayout.SOUTH);
		getContentPane().add(toolbars, java.awt.BorderLayout.NORTH);
	}

	/** Appends each toolbar control's hotkey to its tooltip (the keys come from the current kit's config). */
	private void updateHotkeyHints() {
		hint(keysButton, "show-keys", "List all key bindings");
		hint(wrapToggle, "toggle-word-wrap", "Toggle word wrap");
		hint(darkToggle, null, "Dark editor background");
		hint(rainbowToggle, null, "Color brackets by nesting depth");
		hint(grammarButton(), null, "Edit the grammar of this language and see changes live");
		hint(outlineButton, "toggle-outline", "Dock the outline beside the editor");
		hint(breadcrumbsButton, "toggle-breadcrumbs", "Show where the caret is (class > method)");
		hint(stickyButton, "toggle-sticky-scroll", "Keep the class and method of the top line in view");
		hint(minimapButton, "toggle-minimap", "Show a minimap of the document");
		jButtonLoadFile.setToolTipText("Load a file (Alt+" + (char) jButtonLoadFile.getMnemonic() + ")");
	}

	private void hint(javax.swing.AbstractButton button, String actionName, String text) {
		javax.swing.Action action = actionName == null ? null : jEdtTest.getActionMap().get(actionName);
		String key = action != null && action.getValue(javax.swing.Action.ACCELERATOR_KEY) instanceof javax.swing.KeyStroke ks
			? " (" + jsyntaxpane.actions.ActionUtils.keyStrokeText(ks) + ")" : "";
		button.setToolTipText(text + key);
	}

	private void updateBookmarkButtons() {
		boolean hasBookmarks = !bookmarks.getMarkers().isEmpty();
		previousBookmark.setEnabled(hasBookmarks);
		nextBookmark.setEnabled(hasBookmarks);
		clearBookmarks.setEnabled(hasBookmarks);
	}

	private void navigateBookmark(boolean forward) {
		Map<Integer, Marker> current = bookmarks.getMarkers();
		if (current.isEmpty()) {
			return;
		}
		int caretLine = jEdtTest.getDocument().getDefaultRootElement()
			.getElementIndex(jEdtTest.getCaretPosition()) + 1;
		int first = -1;
		int last = -1;
		int chosen = -1;
		for (int line : current.keySet()) {
			if (first < 0) {
				first = line;
			}
			last = line;
			if (forward && chosen < 0 && line > caretLine) {
				chosen = line;
			} else if (!forward && line < caretLine) {
				chosen = line;
			}
		}
		if (chosen < 0) {
			chosen = forward ? first : last;
		}
		int offset = jEdtTest.getDocument().getDefaultRootElement().getElement(chosen - 1).getStartOffset();
		jEdtTest.setCaretPosition(offset);
		jEdtTest.requestFocusInWindow();
	}

	private void restoreBookmarks(Map<Integer, Marker> saved) {
		for (Map.Entry<Integer, Marker> entry : saved.entrySet()) {
			bookmarks.setMarker(entry.getKey(), entry.getValue());
		}
	}

	/**
	 * This method is called from within the constructor to
	 * initialize the form.
	 * WARNING: Do NOT modify this code. The content of this method is
	 * always regenerated by the Form Editor.
	 */
  // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
  private void initComponents() {

    jToolBar1 = new javax.swing.JToolBar();
    jButtonLoadFile = new javax.swing.JButton();
    jPanel1 = new javax.swing.JPanel();
    lblCaretPos = new javax.swing.JLabel();
    jScrollPane1 = new javax.swing.JScrollPane();
    jEdtTest = new javax.swing.JEditorPane();
    lblToken = new javax.swing.JLabel();
    jCmbLangs = new javax.swing.JComboBox<>();

    setDefaultCloseOperation(javax.swing.WindowConstants.EXIT_ON_CLOSE);
    java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("jsyntaxpane/Bundle"); // NOI18N
    setTitle(bundle.getString("SyntaxTester.title")); // NOI18N

    jToolBar1.setRollover(true);
    jToolBar1.setFocusable(false);

    jButtonLoadFile.setMnemonic('L');
    jButtonLoadFile.setText(bundle.getString("SyntaxTester.jButtonLoadFile.text")); // NOI18N
    jButtonLoadFile.setFocusable(false);
    jButtonLoadFile.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
    jButtonLoadFile.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
    jButtonLoadFile.addActionListener(new java.awt.event.ActionListener() {
      public void actionPerformed(java.awt.event.ActionEvent evt) {
        jButtonLoadFileActionPerformed(evt);
      }
    });
    jToolBar1.add(jButtonLoadFile);

    getContentPane().add(jToolBar1, java.awt.BorderLayout.NORTH);

    lblCaretPos.setHorizontalAlignment(javax.swing.SwingConstants.TRAILING);
    lblCaretPos.setText(bundle.getString("SyntaxTester.lblCaretPos.text")); // NOI18N

    jEdtTest.setContentType(bundle.getString("SyntaxTester.jEdtTest.contentType")); // NOI18N
    jEdtTest.setFont(new java.awt.Font("Monospaced", 0, 13)); // NOI18N
    jEdtTest.setCaretColor(new java.awt.Color(153, 204, 255));
    jEdtTest.addCaretListener(new javax.swing.event.CaretListener() {
      public void caretUpdate(javax.swing.event.CaretEvent evt) {
        jEdtTestCaretUpdate(evt);
      }
    });
    jScrollPane1.setViewportView(jEdtTest);

    lblToken.setFont(new java.awt.Font("Courier New", 0, 12)); // NOI18N
    lblToken.setText(bundle.getString("SyntaxTester.lblToken.text")); // NOI18N

    jCmbLangs.setMaximumRowCount(20);
    jCmbLangs.setFocusable(false);
    jCmbLangs.addItemListener(new java.awt.event.ItemListener() {
      public void itemStateChanged(java.awt.event.ItemEvent evt) {
        jCmbLangsItemStateChanged(evt);
      }
    });

    javax.swing.GroupLayout jPanel1Layout = new javax.swing.GroupLayout(jPanel1);
    jPanel1.setLayout(jPanel1Layout);
    jPanel1Layout.setHorizontalGroup(
      jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGap(0, 727, Short.MAX_VALUE)
      .addGroup(jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
        .addGroup(jPanel1Layout.createSequentialGroup()
          .addGap(0, 0, 0)
          .addGroup(jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 727, Short.MAX_VALUE)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel1Layout.createSequentialGroup()
              .addComponent(jCmbLangs, javax.swing.GroupLayout.PREFERRED_SIZE, 135, javax.swing.GroupLayout.PREFERRED_SIZE)
              .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 473, Short.MAX_VALUE)
              .addComponent(lblCaretPos, javax.swing.GroupLayout.PREFERRED_SIZE, 119, javax.swing.GroupLayout.PREFERRED_SIZE))
            .addGroup(jPanel1Layout.createSequentialGroup()
              .addComponent(lblToken, javax.swing.GroupLayout.DEFAULT_SIZE, 243, Short.MAX_VALUE)
              .addGap(484, 484, 484)))
          .addGap(0, 0, 0)))
    );
    jPanel1Layout.setVerticalGroup(
      jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGap(0, 449, Short.MAX_VALUE)
      .addGroup(jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
        .addGroup(jPanel1Layout.createSequentialGroup()
          .addGap(0, 0, 0)
          .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 406, Short.MAX_VALUE)
          .addGap(0, 0, 0)
          .addComponent(lblToken, javax.swing.GroupLayout.PREFERRED_SIZE, 19, javax.swing.GroupLayout.PREFERRED_SIZE)
          .addGap(0, 0, 0)
          .addGroup(jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
            .addComponent(lblCaretPos, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addComponent(jCmbLangs, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
          .addGap(0, 0, 0)))
    );

    getContentPane().add(jPanel1, java.awt.BorderLayout.CENTER);

    pack();
  }// </editor-fold>//GEN-END:initComponents

    private void jEdtTestCaretUpdate(javax.swing.event.CaretEvent evt) {//GEN-FIRST:event_jEdtTestCaretUpdate
		SyntaxDocument sDoc = ActionUtils.getSyntaxDocument(jEdtTest);
		if (sDoc != null) {
			Token t = ActionUtils.getTokenAtCaret(sDoc, evt.getDot());
			if (t != null) {
				CharSequence tData = t.getText(sDoc);
				if (t.length() > 40) {
					tData = tData.subSequence(0, 40);
				}
				lblToken.setText(t.toString() + ": " + tData);
			} else {
				// null token, remove the status
				lblToken.setText(java.util.ResourceBundle.getBundle("jsyntaxpane/Bundle").getString("NO_TOKEN_AT_CURSOR"));
			}
		}

    }//GEN-LAST:event_jEdtTestCaretUpdate

    private void jCmbLangsItemStateChanged(java.awt.event.ItemEvent evt) {//GEN-FIRST:event_jCmbLangsItemStateChanged
		if (evt.getStateChange() == ItemEvent.SELECTED) {
			String lang = jCmbLangs.getSelectedItem().toString();

			// save the state of the current JEditorPane, as it's Document is about
			// to be replaced.
			String oldText = jEdtTest.getText();
			Map<Integer, Marker> savedBookmarks = bookmarks.getMarkers();

			// install a new DefaultSyntaxKit on the JEditorPane for the requested language.
			jEdtTest.setContentType(lang);
			if (settings != null) settings.restoreZoom(jEdtTest);
			// Recreate the Toolbar
			jToolBar1.removeAll();
			EditorKit kit = jEdtTest.getEditorKit();
			if (kit instanceof DefaultSyntaxKit defaultSyntaxKit) {
				defaultSyntaxKit.addToolBarActions(jEdtTest, jToolBar1);
				bindToolbarComponentActions(defaultSyntaxKit);
			}
			jToolBar1.add(jButtonLoadFile);
			jToolBar1.add(darkToggle);
			jToolBar1.add(themeBox);
			jToolBar1.add(useTabsToggle);
			jToolBar1.add(wrapToggle);
			jToolBar1.add(rainbowToggle);
			jToolBar1.add(keysButton);
			jToolBar1.add(grammarButton());
			outlineButton = componentToggle(ToolIcons.outline(), "jsyntaxpane.components.OutlineComponent");
			breadcrumbsButton = componentToggle(ToolIcons.breadcrumbs(), "jsyntaxpane.components.BreadcrumbComponent");
			stickyButton = componentToggle(ToolIcons.stickyScroll(), "jsyntaxpane.components.StickyScrollComponent");
			minimapButton = componentToggle(ToolIcons.minimap(), "jsyntaxpane.components.MinimapComponent");
			jToolBar1.add(outlineButton);
			jToolBar1.add(breadcrumbsButton);
			jToolBar1.add(stickyButton);
			jToolBar1.add(minimapButton);
			updateHotkeyHints();
			jToolBar1.validate();
			try {
				// setText should not be called (read the JavaDocs).  Better use the read
				// method and create a new document:
				// jEdtTest.read(new StringReader(oldText), lang);

				// ... however, the default read() will trigger a call to insertString() for each line
				// of the document which again will a call to parse(), making the UI freeze for large documents.
				// Therefore, for large texts, its best to create a new document and insert the data in
				// a single operation:
				Document doc = kit.createDefaultDocument();
				doc.insertString(0, oldText, null);				
				jEdtTest.setDocument(doc);
				restoreBookmarks(savedBookmarks);
			} catch (Exception ex) {
				LOG.log(Level.WARNING, "Cannot reload the document", ex);
			}
		}
		jEdtTest.requestFocusInWindow();
    }//GEN-LAST:event_jCmbLangsItemStateChanged

  private void jButtonLoadFileActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_jButtonLoadFileActionPerformed
		final JFileChooser fc = new JFileChooser();
		int returnVal = fc.showOpenDialog(this);
		if (returnVal == JFileChooser.APPROVE_OPTION) try {
			loadFile(fc.getSelectedFile().getPath());
		} catch (IOException ex) {
				LOG.log(Level.WARNING, "Cannot load the file", ex);
		}
  }//GEN-LAST:event_jButtonLoadFileActionPerformed

 	 /** Loads a file and shows in the editor */
	/**
	 * Switches the editor between its Look and Feel colors and a dark
	 * background.  The kit is then reinstalled so that components that pick
	 * their colors on install (line numbers, markers, caret) follow.
	 */
	void setDarkMode(boolean dark) {
		String text = jEdtTest.getText();
		Map<Integer, Marker> savedBookmarks = bookmarks.getMarkers();
		if (dark) {
			jEdtTest.setBackground(new java.awt.Color(0x1e1e1e));
			jEdtTest.setForeground(new java.awt.Color(0xd4d4d4));
		} else {
			jEdtTest.setBackground(javax.swing.UIManager.getColor("EditorPane.background"));
			jEdtTest.setForeground(javax.swing.UIManager.getColor("EditorPane.foreground"));
		}
		EditorKit kit = jEdtTest.getEditorKit();
		jEdtTest.setEditorKit(kit);
		if (settings != null) settings.restoreZoom(jEdtTest);
		try {
			Document doc = kit.createDefaultDocument();
			if (previewDefinition != null && doc instanceof SyntaxDocument syntax) {
				syntax.setLexer(previewDefinition.newLexer());
			}
			doc.insertString(0, text, null);
			jEdtTest.setDocument(doc);
			restoreBookmarks(savedBookmarks);
		} catch (Exception ex) {
			LOG.log(Level.WARNING, "Cannot reload the document", ex);
		}
		if (settings != null) settings.restoreActionComponents(jEdtTest);
		restoreComponent(outlineButton);
		restoreComponent(breadcrumbsButton);
		restoreComponent(stickyButton);
		restoreComponent(minimapButton);
		jEdtTest.requestFocusInWindow();
	}

	private void loadFile(String filename) throws IOException {
		// This will load a file:
		// jEdtTest.read(new FileInputStream(filename), null);

		// ... however, the default read() will trigger a call to insertString() for each line
		// of the document which again will a call to parse(), making the UI freeze for large files.
		// Therefore, for large texts, its best to create a new document and insert the data in
		// a single operation:
		Document doc = jEdtTest.getEditorKit().createDefaultDocument();
		if (previewDefinition != null && doc instanceof SyntaxDocument syntax) {
			syntax.setLexer(previewDefinition.newLexer());
		}
		String str = new String(Files.readAllBytes(Paths.get(filename)));
		try {
			doc.insertString(0, str, null);
		} catch (BadLocationException ex) {
			throw new IOException(ex); // Should never happen
		}
		jEdtTest.setDocument(doc);
	}
	/**
	 * @param args the command line arguments
	 */
	public static void main(String args[]) {

		java.awt.EventQueue.invokeLater(() -> {
			try {
				configureLookAndFeel();
				var folder = Paths.get(System.getProperty("user.home"), ".jsyntaxpane");
				DefaultSyntaxKit.initKit(folder);
				new SyntaxTester(new DemoSettings(folder)).setVisible(true);
			} catch (Exception e) {
				LOG.log(Level.SEVERE, "Cannot start SyntaxTester", e);
				System.exit(2);
			}
		});
	}

	static void configureLookAndFeel() throws UnsupportedLookAndFeelException {
		UIManager.setLookAndFeel(new FlatLightLaf());
	}

  // Variables declaration - do not modify//GEN-BEGIN:variables
  private javax.swing.JToggleButton darkToggle;
  private javax.swing.JComboBox<String> themeBox;
  private javax.swing.JButton jButtonLoadFile;
  private javax.swing.JComboBox<String> jCmbLangs;
  private javax.swing.JEditorPane jEdtTest;
  private javax.swing.JPanel jPanel1;
  private javax.swing.JScrollPane jScrollPane1;
  private javax.swing.JToolBar jToolBar1;
  private javax.swing.JLabel lblCaretPos;
  private javax.swing.JLabel lblToken;
  // End of variables declaration//GEN-END:variables
}
