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
package jsyntaxpane;

import java.awt.Color;
import java.awt.Container;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JEditorPane;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.Document;
import javax.swing.text.EditorKit;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;

import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.DefaultSyntaxAction;
import jsyntaxpane.actions.SyntaxAction;
import jsyntaxpane.components.MultiCaretSupport;
import jsyntaxpane.components.SyntaxComponent;
import jsyntaxpane.components.ZoomSupport;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.util.Configuration;
import jsyntaxpane.util.JarServiceProvider;
import jsyntaxpane.util.ReflectUtils;

/**
 * The DefaultSyntaxKit is the main entry to SyntaxPane.  To use the package, just
 * set the EditorKit of the EditorPane to a new instance of this class.
 *
 * You need to pass a proper lexer to the class.
 *
 * @author ayman, Hanns Holger Rutz
 */
public class DefaultSyntaxKit extends DefaultEditorKit implements ViewFactory {

	public static final String CONFIG_CARETCOLOR = "CaretColor";
	public static final String CONFIG_SELECTION = "SelectionColor";
	/** Caret and selection colors used instead of the above on dark editors */
	public static final String CONFIG_DARK_CARETCOLOR = "DarkCaretColor";
	public static final String CONFIG_DARK_SELECTION = "DarkSelectionColor";
	public static final String CONFIG_COMPONENTS = "Components";
	public static final String CONFIG_MENU = "PopupMenu";
	public static final String CONFIG_TOOLBAR = "Toolbar";
	public static final String CONFIG_TOOLBAR_ROLLOVER = "Toolbar.Buttons.Rollover";
	public static final String CONFIG_TOOLBAR_BORDER = "Toolbar.Buttons.BorderPainted";
	public static final String CONFIG_TOOLBAR_OPAQUE = "Toolbar.Buttons.Opaque";
	public static final String CONFIG_TOOLBAR_BORDER_SIZE = "Toolbar.Buttons.BorderSize";
	private static final Pattern ACTION_KEY_PATTERN = Pattern.compile("Action\\.((\\w|-)+)");
	private static final Pattern DEFAULT_ACTION_PATTERN = Pattern.compile("(DefaultAction.((\\w|-)+)).*");
	private static Font DEFAULT_FONT;
	private static Set<String> CONTENT_TYPES = new HashSet<String>();
	private static Boolean initialized = false;
	private static List<Problem> CONFIG_PROBLEMS = List.of();
	private static volatile Path CONFIG_FOLDER;
	private static String MENU_MASK_STRING = "control ";
	private final Lexer lexer;
	/** Grammar name when the kit is configured by grammar rather than by class, else null */
	private final String syntax;
	/** The grammar behind {@link #syntax}, for its header; null for kits built from a lexer or a class. */
	private final RuleLexer.Definition definition;
	/** The configuration of a kit made from a grammar of its own (not shared, not cached); otherwise null. */
	private final Configuration ownConfig;
	private final String contentType;
	private static final Logger LOG = Logger.getLogger(DefaultSyntaxKit.class.getName());
	private final Map<JEditorPane, List<SyntaxComponent>> editorComponents =
		new WeakHashMap<JEditorPane, List<SyntaxComponent>>();
	private final Map<JEditorPane, JPopupMenu> popupMenu =
		new WeakHashMap<JEditorPane, JPopupMenu>();
	/**
	 * Main Configuration of SyntaxPane EditorKits
	 */
	private static Map<Class<? extends DefaultSyntaxKit>, Configuration> CONFIGS;
	private static final Map<String, Configuration> SYNTAX_CONFIGS = new HashMap<String, Configuration>();
	private static final Set<String> COMPLETIONS_REGISTERED = new HashSet<String>();
	/** The editors a kit is installed on, so that a new theme can repaint them. */
	private static final Set<JEditorPane> EDITORS = java.util.Collections.newSetFromMap(new WeakHashMap<>());

	static {
		SyntaxStyles.addChangeListener(() -> {
			List<JEditorPane> editors;
			synchronized (EDITORS) {
				editors = new ArrayList<>(EDITORS);
			}
			editors.forEach(JEditorPane::repaint);
		});
	}

    private static final String PLATFORM_KEY;

	static {
        // we only need to initialize once.
        if (!initialized) {
            initKit();
        }
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        if ((menuMask & KeyEvent.ALT_DOWN_MASK) != 0) {
            MENU_MASK_STRING = "alt ";
        } else if ((menuMask & KeyEvent.META_DOWN_MASK) != 0) {
            MENU_MASK_STRING = "meta ";
        }

        String osName = System.getProperty("os.name");
        if (osName.contains("Linux"))
            PLATFORM_KEY = ".LinuxKey";
        else if (osName.contains("Mac"))
            PLATFORM_KEY = ".MacKey";
        else
            PLATFORM_KEY = ".WindowsKey";
	}
	private static final String ACTION_MENU_TEXT = "MenuText";

	/**
	 * Creates a new Kit for the given language
	 */
	public DefaultSyntaxKit(Lexer lexer) {
		super();
		this.lexer = lexer;
		this.syntax = null;
		this.definition = null;
		this.ownConfig = null;
		this.contentType = contentTypeOf(getClass());
	}

	/**
	 * Creates a kit for a grammar you hold in memory, for example one being edited, with the settings of its
	 * header ({@code comment}, {@code popup}, ...) applied. Nothing is registered or cached, so creating a
	 * kit again from a changed grammar picks up the changes. {@code name} selects translations
	 * ({@code jsyntaxpane/<name>_<locale>.properties}) and the content type {@code text/<name>}.
	 */
	public DefaultSyntaxKit(String name, RuleLexer.Definition definition) {
		super();
		this.lexer = definition.newLexer();
		this.syntax = name;
		this.definition = definition;
		this.ownConfig = buildConfig(name, definition);
		this.contentType = "text/" + name;
	}

	/**
	 * Creates a kit for a bundled grammar by name, for example {@code new DefaultSyntaxKit("python")}
	 * uses {@code jsyntaxpane/python.syntax}. No class per language is needed for this; use
	 * {@code editor.setEditorKitForContentType(type, kit)} or {@code editor.setEditorKit(kit)}.
	 * For a grammar of your own use {@link #DefaultSyntaxKit(Lexer)} with
	 * {@code RuleLexer.read(reader).newLexer()}.
	 *
	 * @throws IllegalArgumentException if the grammar does not exist
	 */
	public DefaultSyntaxKit(String syntaxName) {
		super();
		this.definition = RuleLexer.bundled(syntaxName);
		this.ownConfig = null;
		this.lexer = definition.newLexer();
		this.syntax = syntaxName;
		this.contentType = "text/" + syntaxName;
	}

	/**
	 * Creates a kit whose lexer is the bundled rule grammar named after the kit class:
	 * {@code PythonSyntaxKit} uses {@code jsyntaxpane/python.syntax}, {@code DOSBatchSyntaxKit}
	 * uses {@code jsyntaxpane/dosbatch.syntax}. See {@link #syntaxName(Class)}.
	 *
	 * @throws IllegalArgumentException if the grammar does not exist
	 */
	protected DefaultSyntaxKit() {
		super();
		if (getClass().getClassLoader() instanceof TypeLoader tl) {
			this.syntax = tl.syntax;
			this.contentType = tl.type;
			this.definition = tl.definition();
			this.ownConfig = null;
			this.lexer = definition.newLexer();
		} else {
			this.syntax = null;
			this.definition = null;
			this.ownConfig = null;
			this.contentType = contentTypeOf(getClass());
			this.lexer = RuleLexer.bundled(syntaxName(getClass())).newLexer();
		}
	}

	/**
	 * The name of the grammar a kit class uses by convention: the simple class name without a
	 * trailing {@code SyntaxKit}, in lower case.
	 */
	public static String syntaxName(Class<? extends DefaultSyntaxKit> kit) {
		String name = kit.getSimpleName();
		if (name.endsWith("SyntaxKit") && name.length() > "SyntaxKit".length()) {
			name = name.substring(0, name.length() - "SyntaxKit".length());
		}
		return name.toLowerCase(Locale.ROOT);
	}

	/**
	 * Adds UI components to the pane
     *
	 * @param editorPane    a component to install this kit for
	 */
	public void addComponents(JEditorPane editorPane) {
		// install the components to the editor:
		String[] components = getConfig().getPropertyList(CONFIG_COMPONENTS);
		for (String c : components) {
			installComponent(editorPane, c);
		}
	}

	/**
	 * Creates a SyntaxComponent of the the given class name and installs it on the pane
	 */
	public void installComponent(JEditorPane pane, String className) {
		try {
			Class<?> compClass = ReflectUtils.loadClass(className);
			SyntaxComponent comp = (SyntaxComponent) compClass.getDeclaredConstructor().newInstance();
			comp.config(getConfig());
			comp.install(pane);
			if (editorComponents.get(pane) == null) {
				editorComponents.put(pane, new ArrayList<SyntaxComponent>());
			}
			editorComponents.get(pane).add(comp);
		} catch (InvocationTargetException ex) {
			Throwable cause = ex.getCause();
			if (cause instanceof RuntimeException runtime) {
				throw runtime;
			}
			if (cause instanceof Error error) {
				throw error;
			}
			throw new IllegalStateException("Cannot create component class: " + className, cause);
		} catch (ReflectiveOperationException ex) {
			LOG.log(Level.SEVERE, null, ex);
		}
    }

	/**
	 * Finds the SyntaxComponent with given class name that is installed
	 * on the given pane, then de-installs and removes it fom the
	 * editorComponents list
	 */
	public void deinstallComponent(JEditorPane pane, String className) {
		for (SyntaxComponent c : editorComponents.get(pane)) {
			if (c.getClass().getName().equals(className)) {
				c.deinstall(pane);
				editorComponents.get(pane).remove(c);
				break;
			}
		}
	}

	/**
	 * Checks if the component with given class-name is installed on the pane.
     *
	 * @return true if component is installed, false otherwise
	 */
	public boolean isComponentInstalled(JEditorPane pane, String className) {
		for (SyntaxComponent c : editorComponents.get(pane)) {
			if (c.getClass().getName().equals(className)) {
				return true;
			}
		}
		return false;
	}

	/** The installed component of the type on the pane, or null. */
	public <T extends SyntaxComponent> T getComponent(JEditorPane pane, Class<T> type) {
		List<SyntaxComponent> list = editorComponents.get(pane);
		if (list != null) {
			for (SyntaxComponent c : list) {
				if (type.isInstance(c)) {
					return type.cast(c);
				}
			}
		}
		return null;
	}

	/**
	 * Toggles the component with given class-name.  If component is found
	 * and installed, then it is uninstalled.  Otherwise a new one is
	 * installed
     *
	 * @return true if component was installed, false if it was removed
	 */
	public boolean toggleComponent(JEditorPane pane, String className) {
		for (SyntaxComponent c : editorComponents.get(pane)) {
			if (c.getClass().getName().equals(className)) {
				c.deinstall(pane);
				editorComponents.get(pane).remove(c);
				return false;
			}
		}
		installComponent(pane, className);
		return true;
	}

    @Override
    public void read(Reader in, Document doc, int pos)
            throws IOException, BadLocationException {
        super.read(in, doc, pos);
        // ((SyntaxDocument) doc).clearUndos();
    }

        /**
         * Adds a popup menu to the editorPane if needed.
         */
	public void addPopupMenu(JEditorPane editorPane) {
		String[] menuItems = getConfig().getPropertyList(CONFIG_MENU);
		if (menuItems == null || menuItems.length == 0) {
			return;
		}
		popupMenu.put(editorPane, new JPopupMenu());
		JMenu stack = null;
		for (String menuString : menuItems) {

			// create the Popup menu
			if (menuString.equals("-")) {
				popupMenu.get(editorPane).addSeparator();
			} else if (menuString.startsWith(">")) {
				JMenu sub = new JMenu(menuString.substring(1));
				popupMenu.get(editorPane).add(sub);
				stack = sub;
			} else if (menuString.startsWith("<")) {
				Container parent = stack == null ? null : stack.getParent();
				stack = parent instanceof JMenu menu ? menu : null;
			} else {
				Action action = editorPane.getActionMap().get(menuString);
				if (action != null) {
					JMenuItem menuItem;
					if (action.getValue(Action.SELECTED_KEY) != null) {
						menuItem = new JCheckBoxMenuItem(action);
					} else {
						menuItem = new JMenuItem(action);
					}
					// Use our own property if it was set for the menu text
					if (action.getValue(ACTION_MENU_TEXT) != null) {
						menuItem.setText((String) action.getValue(ACTION_MENU_TEXT));
					}
					if (stack == null) {
						popupMenu.get(editorPane).add(menuItem);
					} else {
						stack.add(menuItem);
					}
				}
			}
		}
		editorPane.setComponentPopupMenu(popupMenu.get(editorPane));
	}

	/**
	 * Adds all pop-up menu items to a Toolbar.  <b>You need to call the validate method
	 * on the toolbar after this is done to layout the buttons.</b>
	 * Only Actions which have a SMALL_ICON property will be added to the toolbar
	 * There are three Configuration Keys that affect the appearance of the added buttons:
	 * CONFIG_TOOLBAR_ROLLOVER, CONFIG_TOOLBAR_BORDER, CONFIG_TOOLBAR_OPAQUE
	 */
	public void addToolBarActions(JEditorPane editorPane, JToolBar toolbar) {
		String[] toolBarItems = getConfig().getPropertyList(CONFIG_TOOLBAR);
		if (toolBarItems == null || toolBarItems.length == 0) {
			toolBarItems = getConfig().getPropertyList(CONFIG_MENU);
			if (toolBarItems == null || toolBarItems.length == 0) {
				return;
			}
		}
		boolean btnRolloverEnabled = getConfig().getBoolean(CONFIG_TOOLBAR_ROLLOVER, true);
		boolean btnBorderPainted = getConfig().getBoolean(CONFIG_TOOLBAR_BORDER, false);
		boolean btnOpaque = getConfig().getBoolean(CONFIG_TOOLBAR_OPAQUE, false);
		int btnBorderSize = getConfig().getInteger(CONFIG_TOOLBAR_BORDER_SIZE, 2);
		for (String menuString : toolBarItems) {
			if (menuString.equals("-") ||
				menuString.startsWith("<") ||
				menuString.startsWith(">")) {
				toolbar.addSeparator();
			} else {
				Action action = editorPane.getActionMap().get(menuString);
				if (action != null && action.getValue(Action.SMALL_ICON) != null) {
					JButton b = toolbar.add(action);
					b.setToolTipText(ActionUtils.tooltipWithKey(action));
					b.setRolloverEnabled(btnRolloverEnabled);
					b.setBorderPainted(btnBorderPainted);
					b.setOpaque(btnOpaque);
					b.setFocusable(false);
					b.setBorder(BorderFactory.createEmptyBorder(btnBorderSize,
						btnBorderSize, btnBorderSize, btnBorderSize));
				}
			}
		}
	}

	@Override
	public ViewFactory getViewFactory() {
		return this;
	}

	@Override
	public View create(Element element) {
		if (isWordWrap(element.getDocument())) {
			return new WrappedSyntaxView(element, getConfig());
		}
		if (lexer != null && lexer.fold() != null && element.getDocument() instanceof SyntaxDocument) {
			return new FoldingSyntaxView(element, getConfig());
		}
		return new SyntaxView(element, getConfig());
	}

	/** Document property that overrides the {@code WordWrap} configuration key. */
	public static final String PROPERTY_WORD_WRAP = "jsyntaxpane.WordWrap";
	public static final String CONFIG_WORD_WRAP = "WordWrap";

	private boolean isWordWrap(javax.swing.text.Document doc) {
		Object v = doc.getProperty(PROPERTY_WORD_WRAP);
		return v instanceof Boolean b ? b : getConfig().getBoolean(CONFIG_WORD_WRAP, false);
	}

	/** Whether the editor's document currently wraps lines. */
	public static boolean isWordWrap(JEditorPane pane) {
		return pane.getUI().getRootView(pane).getView(0) instanceof WrappedSyntaxView;
	}

	/** Document property that overrides the {@code RainbowBrackets} configuration key. */
	public static final String PROPERTY_RAINBOW = "jsyntaxpane.RainbowBrackets";

	/** Whether the editor is configured to color brackets by nesting depth. */
	public static boolean isRainbowBrackets(JEditorPane pane) {
		Object value = pane.getDocument().getProperty(PROPERTY_RAINBOW);
		if (value instanceof Boolean enabled) {
			return enabled;
		}
		return pane.getEditorKit() instanceof DefaultSyntaxKit kit
			&& kit.getConfig().getBoolean("RainbowBrackets", true);
	}

	/** Turns rainbow brackets on or off for the editor (rebuilds its view). */
	public static void setRainbowBrackets(JEditorPane pane, boolean on) {
		boolean old = isRainbowBrackets(pane);
		pane.getDocument().putProperty(PROPERTY_RAINBOW, on);
		pane.updateUI();
		pane.revalidate();
		pane.repaint();
		pane.firePropertyChange(PROPERTY_RAINBOW, old, on);
	}

	/** Turns word wrapping on or off for the editor (rebuilds its view). */
	public static void setWordWrap(JEditorPane pane, boolean wrap) {
		boolean old = isWordWrap(pane);
		pane.getDocument().putProperty(PROPERTY_WORD_WRAP, wrap);
		pane.updateUI();
		pane.revalidate();
		pane.repaint();
		pane.firePropertyChange(PROPERTY_WORD_WRAP, old, wrap);
	}

	/**
	 * Installs the View on the given EditorPane.  This is called by Swing and
	 * can be used to do anything you need on the JEditorPane control.  Here
	 * I set some default Actions.
	 */
	@Override
	public void install(JEditorPane editorPane) {
		super.install(editorPane);
		synchronized (EDITORS) {
			EDITORS.add(editorPane);
		}
		// get our font
		String fontName = getProperty("DefaultFont");
		Font font = DEFAULT_FONT;
		if (fontName != null) {
			font = Font.decode(fontName);
		}
		editorPane.setFont(font);
		Configuration conf = getConfig();
		if (SyntaxStyles.isDark(editorPane.getBackground())) {
			// follow the Look and Feel unless the configuration says otherwise
			editorPane.setCaretColor(conf.getColor(CONFIG_DARK_CARETCOLOR, editorPane.getForeground()));
			Color selectionColor = conf.getColor(CONFIG_DARK_SELECTION, null);
			if (selectionColor != null) {
				editorPane.setSelectionColor(selectionColor);
			}
		} else {
			editorPane.setCaretColor(conf.getColor(CONFIG_CARETCOLOR, Color.BLACK));
			editorPane.setSelectionColor(conf.getColor(CONFIG_SELECTION, new Color(0x99ccff)));
		}
		addActions(editorPane);
		ZoomSupport.install(editorPane, conf);
		MultiCaretSupport.install(editorPane, conf);
		addComponents(editorPane);
		addPopupMenu(editorPane);
	}

	@Override
	public void deinstall(JEditorPane editorPane) {
		ZoomSupport.deinstall(editorPane);
		MultiCaretSupport.deinstall(editorPane);
		List<SyntaxComponent> components = editorComponents.remove(editorPane);
		if (components != null) {
			for (SyntaxComponent c : components) {
				c.deinstall(editorPane);
			}
		}
		editorPane.getInputMap().clear();
        ActionMap m = editorPane.getActionMap();
        for (Object key : editorPane.getActionMap().keys()) {
            Action a = m.get(key);
            if (a instanceof SyntaxAction syntaxAction) {
                syntaxAction.deinstall(editorPane);
            }
        }
        m.clear();
	}

	/**
	 * Adds keyboard actions to this control using the Configuration we have
	 * This is revised to properly use InputMap and ActionMap of the component
	 * instead of using the KeyMaps directly.
     *
	 * @param editorPane    the component to attach the actions to
	 */
	public void addActions(JEditorPane editorPane) {
		InputMap imap = new InputMap();
		imap.setParent(editorPane.getInputMap());
		ActionMap amap = new ActionMap();
		amap.setParent(editorPane.getActionMap());

		for (Configuration.StringKeyMatcher m : getConfig().getKeys(ACTION_KEY_PATTERN)) {
			String[] values = Configuration.COMMA_SEPARATOR.split(
				m.value);
			String actionClass = values[0];
			String actionName = m.group1;
			if (actionClass.isEmpty() || actionClass.equalsIgnoreCase("none")) {
				continue;	// "Action.name =" in a kit config removes an action it inherits
			}
			SyntaxAction action = createAction(actionClass);
			// The configuration keys will need to be prefixed by Action
			// to make it more readable in the Configuration files.
			action.install(editorPane, getConfig(), DefaultSyntaxAction.ACTION_PREFIX + actionName);
			// Add the action to the component also
			amap.put(actionName, action);
			// Now bind all the keys to the Action we have using the InputMap
            String platformKey = getProperty(m.key + PLATFORM_KEY);
			for (int i = 1; i < values.length; i++) {
				String ksString         = values[i].replace("menu ", MENU_MASK_STRING);
                String keyStrokeString  = platformKey == null ? ksString : platformKey;
				KeyStroke ks = KeyStroke.getKeyStroke(keyStrokeString);
				// we may have more than onr value ( for key action ), but we will use the
				// last one in the single value here.  This will display the key in the
				// popup menus.  Pretty neat.
				if (ks == null) {
					throw new IllegalArgumentException("Invalid KeyStroke: " +
						keyStrokeString);
				}
				action.putValue(Action.ACCELERATOR_KEY, ks);
				imap.put(ks, actionName);
			}
		}

		// Now configure the Default actions for better display in the popup menu
		for (Configuration.StringKeyMatcher m : getConfig().getKeys(DEFAULT_ACTION_PATTERN)) {
			String name = m.matcher.group(2);
			Action action = editorPane.getActionMap().get(name);
			if (action != null) {
				configActionProperties(action, name, m.group1);
			}
			// The below commented block does find the keys for the default Actions
			// using InputMap, however there are multiple bound keys for the
			// default actions that displaying them in the menu will probably not
			// be the most obvious binding
            /*
			for (KeyStroke key : imap.allKeys()) {
			Object o = imap.get(key);
			if(name.equals(o)) {
			action.putValue(Action.ACCELERATOR_KEY, key);
			break;
			}
			}
			 */
		}
		editorPane.setActionMap(amap);
		editorPane.setInputMap(JTextComponent.WHEN_FOCUSED, imap);
	}

	private void configActionProperties(Action action, String actionName, String configKey) {

		// if we have an icon, then load it:
		String iconLoc = getConfig().getString(configKey + ".SmallIcon", actionName + ".png");
		URL loc = this.getClass().getClassLoader().getResource(DefaultSyntaxAction.SMALL_ICONS_LOC_PREFIX + iconLoc);
		if (loc != null) {
			ImageIcon i = new ImageIcon(loc);
			action.putValue(Action.SMALL_ICON, i);
		}
		// Set the menu text.  Use the Action.NAME property, unless it is
		// already set.
		// The NAME would be set for default actions, and we should not change those names.
		// so we will put another property and use it for the menu text
		String name = getProperty(configKey + ".MenuText");
		if (action.getValue(Action.NAME) == null) {
			action.putValue(Action.NAME, name);
		} else {
			action.putValue(ACTION_MENU_TEXT, name);
		}
		// Set the menu tooltips
		String shortDesc = getProperty(configKey + ".ToolTip");
		if (shortDesc != null) {
			action.putValue(Action.SHORT_DESCRIPTION, shortDesc);
		} else {
			action.putValue(Action.SHORT_DESCRIPTION, name);
		}
	}

	private SyntaxAction createAction(String actionClassName) {
		SyntaxAction action;
		try {
			Class<?> clazz = ReflectUtils.loadClass(actionClassName);
			action = (SyntaxAction) clazz.getDeclaredConstructor().newInstance();
		} catch (InvocationTargetException ex) {
			Throwable cause = ex.getCause();
			if (cause instanceof ClassCastException) {
				throw new IllegalArgumentException("Cannot create action class: " + actionClassName, cause);
			}
			if (cause instanceof RuntimeException runtime) {
				throw runtime;
			}
			if (cause instanceof Error error) {
				throw error;
			}
			throw new IllegalArgumentException("Cannot create action class: " + actionClassName, cause);
		} catch (InstantiationException | NoSuchMethodException ex) {
			throw new IllegalArgumentException("Cannot create action class: " +
				actionClassName + ". Ensure it has default constructor.", ex);
        } catch (IllegalAccessException ex) {
            throw new IllegalArgumentException("Cannot create action class: " +
                    actionClassName, ex);
        } catch (ClassNotFoundException ex) {
            throw new IllegalArgumentException("Cannot create action class: " +
                    actionClassName, ex);
		} catch (ClassCastException ex) {
			throw new IllegalArgumentException("Cannot create action class: " +
				actionClassName, ex);
		}
        return action;
	}

	/**
	 * This is called by Swing to create a Document for the JEditorPane document
	 * This may be called before you actually get a reference to the control.
	 * We use it here to create a proper lexer and pass it to the
	 * SyntaxDocument we return.
	 */
	@Override
	public Document createDefaultDocument() {
		return new SyntaxDocument(lexer);
	}

	/** Applies this kit's lexer to an existing document, retaining its text and undo history. */
	public void applyLexer(SyntaxDocument document) {
		document.setLexer(lexer);
	}

	/**
	 * This is called to initialize the list of <code>Lexer</code>s we have.
	 * You can call  this at initialization, or it will be called when needed.
	 * The method will also add the appropriate EditorKit classes to the
	 * corresponding ContentType of the JEditorPane.  After this is called,
	 * you can simply call the editor.setContentType("text/java") on the
	 * control and you will be done.
	 */
	public synchronized static void initKit() {
		initFont();

		// the content types the bundled grammars declare with their `type` lines
		for (String line : JarServiceProvider.readLines("jsyntaxpane/grammars")) {
			if (!line.isEmpty() && line.charAt(0) != '#') {
				registerHeaderTypes(line, RuleLexer.bundled(line));
			}
		}
		initialized = true;
		// bundled example completions; applications can change them with CompletionProviders
		jsyntaxpane.completion.ExampleCompletions.registerAll();
	}

	/** Sets the default font from the {@code DefaultFont} setting, else the first good monospaced font found. */
	private static void initFont() {
		DEFAULT_FONT = null;
		// attempt to find a suitable default font
		String defaultFont = getConfig(DefaultSyntaxKit.class).getString("DefaultFont");
		if (defaultFont != null) {
			DEFAULT_FONT = Font.decode(defaultFont);
		} else {
			GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
			String[] fonts = ge.getAvailableFontFamilyNames();
			Arrays.sort(fonts);
			for (String family : new String[] {"Cascadia Mono", "Consolas", "JetBrains Mono", "DejaVu Sans Mono", "Menlo"}) {
				if (Arrays.binarySearch(fonts, family) >= 0) {
					DEFAULT_FONT = new Font(family, Font.PLAIN, 13);
					break;
				}
			}
			if (DEFAULT_FONT == null) {
				DEFAULT_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 13);
			}
		}
	}

	/**
	 * Like {@link #initKit()}, then applies the configuration folder {@code dir}: its {@code config.properties}
	 * overrides the bundled defaults. Creates the folder and a commented configuration template if
	 * missing, when possible. See docs/CONFIG-FOLDER.md. Call it before creating editors.
	 * <p>
	 * Never throws for a bad user file and never prints: the problems are returned (and kept for
	 * {@link #getConfigProblems()}, and logged at WARNING), and the bad item is skipped.
	 *
	 * @return the problems found, empty when everything loaded
	 */
	public synchronized static List<Problem> initKit(Path dir) {
		Objects.requireNonNull(dir, "dir");
		CONFIG_FOLDER = dir.toAbsolutePath().normalize();
		List<Problem> problems = new ArrayList<>();
		createConfigTemplate(dir);
		if (Files.isDirectory(dir)) {
			loadUserConfig(dir.resolve("config.properties"), problems);
			loadUserGrammars(dir.resolve("grammars"), problems);
			Themes.loadFolder(dir.resolve("themes"), problems);
		}
		String theme = getConfig(DefaultSyntaxKit.class).getString("Theme");
		if (theme != null && !theme.isBlank()) {
			try {
				setTheme(theme.strip());
			} catch (IllegalArgumentException ex) {
				problems.add(new Problem(dir.resolve("config.properties"), 0, "Theme: " + ex.getMessage()
					+ "; no theme applied", Problem.Severity.ERROR));
			}
		}
		initFont();
		problems.forEach(p -> LOG.log(Level.WARNING, "{0}: {1}", new Object[]{p.severity(), p}));
		CONFIG_PROBLEMS = List.copyOf(problems);
		return CONFIG_PROBLEMS;
	}

	private static void createConfigTemplate(Path dir) {
		Path file = dir.resolve("config.properties");
		try {
			Files.createDirectories(dir);
			if (Files.exists(file)) {
				if (!Files.isRegularFile(file)) {
					LOG.log(Level.WARNING, "Cannot create configuration template: {0} is not a regular file", file);
				}
				return;
			}
			String resource = "/META-INF/services/jsyntaxpane/defaultsyntaxkit/config.properties";
			String defaults;
			try (InputStream in = DefaultSyntaxKit.class.getResourceAsStream(resource)) {
				if (in == null) {
					throw new IOException("bundled configuration not found: " + resource);
				}
				defaults = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
			StringBuilder template = new StringBuilder(
				"# Uncomment settings to override the bundled defaults.\n"
				+ "# For multi-line settings, uncomment every line of the value.\n"
				+ "# Theme = monokai\n"
				+ "# DefaultFont = Monospaced-PLAIN-13\n\n");
			defaults.lines().forEach(line -> {
				String trimmed = line.stripLeading();
				if (!trimmed.isEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("!")) {
					template.append("# ");
				}
				template.append(line).append('\n');
			});
			Files.writeString(file, template, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
		} catch (FileAlreadyExistsException ex) {
			if (!Files.isDirectory(dir)) {
				LOG.log(Level.WARNING, "Cannot create configuration folder " + dir, ex);
			}
		} catch (IOException | SecurityException ex) {
			LOG.log(Level.WARNING, "Cannot create configuration template " + file, ex);
		}
	}

	/** Bundled grammar names, from the index. */
	private static Set<String> bundledNames() {
		Set<String> names = new HashSet<>();
		for (String line : JarServiceProvider.readLines("jsyntaxpane/grammars")) {
			if (!line.isEmpty() && line.charAt(0) != '#') {
				names.add(line);
			}
		}
		return names;
	}

	/**
	 * Reads {@code *.syntax} from the folder. A grammar named like a bundled one replaces it; one that
	 * fails is skipped with a Problem and any bundled grammar of that name stays in use.
	 */
	private static void loadUserGrammars(Path folder, List<Problem> problems) {
		if (!Files.isDirectory(folder)) {
			return;
		}
		List<Path> files;
		try (var stream = Files.list(folder)) {
			files = stream.filter(f -> f.getFileName().toString().endsWith(".syntax") && Files.isRegularFile(f))
				.sorted().toList();
		} catch (IOException ex) {
			problems.add(new Problem(folder, 0, "cannot list, ignored: " + ex.getMessage(), Problem.Severity.ERROR));
			return;
		}
		RuleLexer.Imports imports = name -> {
			Path f = name.matches("[\\w-]+") ? folder.resolve(name + ".syntax") : null;
			return f != null && Files.isRegularFile(f) ? Files.newBufferedReader(f, StandardCharsets.UTF_8)
				: RuleLexer.bundledReader(name);
		};
		Map<String, RuleLexer.Definition> parsed = new java.util.TreeMap<>();
		Map<String, Path> paths = new HashMap<>();
		for (Path file : files) {
			String fileName = file.getFileName().toString();
			String name = fileName.substring(0, fileName.length() - ".syntax".length());
			try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				parsed.put(name, RuleLexer.read(in, imports));
				paths.put(name, file);
			} catch (IllegalArgumentException ex) {
				java.util.regex.Matcher m = Pattern.compile("^Line (\\d+): (.*)", Pattern.DOTALL).matcher(String.valueOf(ex.getMessage()));
				problems.add(m.matches()
					? new Problem(file, Integer.parseInt(m.group(1)), m.group(2) + "; grammar skipped", Problem.Severity.ERROR)
					: new Problem(file, 0, ex.getMessage() + "; grammar skipped", Problem.Severity.ERROR));
			} catch (IOException | RuntimeException ex) {
				problems.add(new Problem(file, 0, "cannot read, grammar skipped: " + ex, Problem.Severity.ERROR));
			}
		}
		// `extends` must name a bundled grammar or another user grammar that loaded
		Set<String> known = bundledNames();
		known.addAll(parsed.keySet());
		boolean removed = true;
		while (removed) {
			removed = false;
			for (var it = parsed.entrySet().iterator(); it.hasNext();) {
				var e = it.next();
				String parent = e.getValue().header().extendsName();
				if (parent != null && !known.contains(parent.trim())) {
					problems.add(new Problem(paths.get(e.getKey()), 0, "extends unknown grammar '" + parent.trim()
						+ "'; grammar skipped", Problem.Severity.ERROR));
					known.remove(e.getKey());
					it.remove();
					removed = true;
				}
			}
		}
		if (parsed.isEmpty()) {
			return;
		}
		Set<String> bundled = bundledNames();
		Map<String, String> claimed = new HashMap<>();
		synchronized (DefaultSyntaxKit.class) {
			parsed.forEach(RuleLexer::replaceBundled);
			SYNTAX_CONFIGS.clear();
			COMPLETIONS_REGISTERED.clear();
		}
		parsed.forEach((name, grammar) -> {
			Path file = paths.get(name);
			if (grammar.isPatternLibrary()) {
				return;
			}
			List<String> types = grammar.header().types();
			if (types.isEmpty() && !bundled.contains(name)) {
				problems.add(new Problem(file, 0, "no 'type' line, so no content type uses this grammar",
					Problem.Severity.WARNING));
			}
			List<String> served = new ArrayList<>();
			for (String type : types) {
				String other = claimed.putIfAbsent(type, name);
				if (other != null) {
					problems.add(new Problem(file, 0, "content type " + type + " is already taken by " + other
						+ ".syntax, not registered here", Problem.Severity.WARNING));
				} else {
					registerGrammar(type, name, grammar);
					served.add(type);
				}
			}
			if (!served.isEmpty()) {
				jsyntaxpane.workspace.ContentTypes.registerGrammar(served.get(0), grammar.header().files());
			}
		});
	}

	/**
	 * Applies a colour theme (bundled, or from the {@code themes} folder given to {@link #initKit(Path)}), or none
	 * for {@code null}. It replaces the token colours of the default configuration; open editors repaint with the
	 * new colours at once (the dark or light palette still follows each editor's background, so a dark theme shows
	 * on a dark editor, see {@link #isDarkTheme}). Keys a kit defines itself still win.
	 *
	 * @throws IllegalArgumentException if there is no such theme
	 */
	public static void setTheme(String name) {
		Themes.apply(name, getConfig(DefaultSyntaxKit.class));
	}

	/**
	 * Whether a theme is meant for dark editors (true), light ones (false), or both or unknown (null): a theme
	 * with only {@code DarkStyle.*} keys has no effect on a light editor, and the other way round.
	 */
	public static Boolean isDarkTheme(String name) {
		return Themes.isDark(name);
	}

	/** The name of the applied theme, or null. */
	public static String getTheme() {
		return Themes.current();
	}

	/** Names of the available themes: the bundled ones and those of the configuration folder, sorted. */
	public static List<String> getThemes() {
		return Themes.names();
	}

	/** The folder given to the last {@link #initKit(Path)}, or null if it was not called with one. */
	public static Path getConfigFolder() {
		return CONFIG_FOLDER;
	}

	/** The problems of the last {@link #initKit(Path)}; empty if it was not called. */
	public synchronized static List<Problem> getConfigProblems() {
		return CONFIG_PROBLEMS;
	}

	private static void loadUserConfig(Path file, List<Problem> problems) {
		if (!Files.isRegularFile(file)) {
			return;
		}
		List<String> lines;
		try {
			lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		} catch (IOException ex) {
			problems.add(new Problem(file, 0, "cannot read, ignored: " + ex.getMessage(), Problem.Severity.ERROR));
			return;
		}
		Properties props = new Properties();
		try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			props.load(in);
		} catch (IOException | IllegalArgumentException ex) {
			problems.add(new Problem(file, 0, "cannot parse, ignored: " + ex.getMessage(), Problem.Severity.ERROR));
			return;
		}
		boolean continued = false;
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i).strip();
			boolean wasContinued = continued;
			int slashes = 0;
			for (int k = line.length() - 1; k >= 0 && line.charAt(k) == '\\'; k--) {
				slashes++;
			}
			continued = slashes % 2 == 1;
			if (wasContinued || line.isEmpty() || line.charAt(0) == '#' || line.charAt(0) == '!') {
				continue;
			}
			if (line.chars().noneMatch(c -> c == '=' || c == ':' || Character.isWhitespace(c))) {
				problems.add(new Problem(file, i + 1, "no '=' in '" + line + "', line ignored", Problem.Severity.WARNING));
				props.remove(line);
			}
		}
		getConfig(DefaultSyntaxKit.class).putAll(props);
	}

	/**
	 * Registers a content type that uses the bundled grammar {@code jsyntaxpane/<syntaxName>.syntax},
	 * for example {@code registerSyntax("text/python", "python")}. No kit class is needed.
	 *
	 * @throws IllegalArgumentException if the grammar does not exist
	 */
	public static void registerSyntax(String type, String syntaxName) {
		registerSyntax(type, syntaxName, RuleLexer.bundled(syntaxName));
	}

	/**
	 * Registers a content type that uses a grammar of your own, for example
	 * {@code registerSyntax("text/mine", "mine", RuleLexer.read(reader))}. The name selects the
	 * configuration ({@code META-INF/services/jsyntaxpane/syntaxkits/<name>syntaxkit/config.properties}).
	 */
	public static void registerSyntax(String type, String syntaxName, RuleLexer.Definition definition) {
		RuleLexer.Definition grammar = definition != null ? definition : RuleLexer.bundled(syntaxName);
		registerGrammar(type, syntaxName, definition);
		registerHeaderTypes(syntaxName, grammar);
		jsyntaxpane.workspace.ContentTypes.registerGrammar(type, grammar.header().files());
	}

	private static void registerGrammar(String type, String syntaxName, RuleLexer.Definition definition) {
		JEditorPane.registerEditorKitForContentType(type, jsyntaxpane.syntaxkits.GrammarKit.class.getName(),
			new TypeLoader(type, syntaxName, definition));
		CONTENT_TYPES.add(type);
		RuleLexer.Definition grammar = definition != null ? definition : RuleLexer.bundled(syntaxName);
		CompletionProviders.registerGrammarProviders(type, grammar.header().abbreviations(), grammar.header().completionItems());
	}

	/** Registers the {@code type}s a grammar's header declares, except those that already have a kit. */
	private static void registerHeaderTypes(String syntaxName, RuleLexer.Definition definition) {
		for (String type : definition.header().types()) {
			if (!CONTENT_TYPES.contains(type)) {
				registerGrammar(type, syntaxName, definition);
			}
		}
	}

	/**
	 * JEditorPane creates a kit from a class name and gives it nothing else, so one copy of
	 * GrammarKit is defined per content type by its own loader, which carries the grammar.
	 */
	private static final class TypeLoader extends ClassLoader {
		private static final String KIT = jsyntaxpane.syntaxkits.GrammarKit.class.getName();
		final String type;
		final String syntax;
		private final RuleLexer.Definition given;

		TypeLoader(String type, String syntax, RuleLexer.Definition definition) {
			super(DefaultSyntaxKit.class.getClassLoader());
			this.type = type;
			this.syntax = syntax;
			this.given = definition;
		}

		RuleLexer.Definition definition() {
			return given != null ? given : RuleLexer.bundled(syntax);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (!name.equals(KIT)) {
				return super.loadClass(name, resolve);
			}
			synchronized (getClassLoadingLock(name)) {
				Class<?> c = findLoadedClass(name);
				if (c == null) {
					try (java.io.InputStream in = jsyntaxpane.syntaxkits.GrammarKit.class
							.getResourceAsStream("GrammarKit.class")) {
						byte[] bytes = in.readAllBytes();
						c = defineClass(name, bytes, 0, bytes.length);
					} catch (IOException ex) {
						throw new ClassNotFoundException(name, ex);
					}
				}
				return c;
			}
		}
	}

	/**
	 * Registers the given content type to use the given class name as its kit.
	 * When this is called, an entry is added into the private HashMap of the
	 * registered editors kits.  This is needed so that the SyntaxPane library
	 * has it's own registration of all the EditorKits
	 */
	public static void registerContentType(String type, String className) {
		try {
			// ensure the class is available and that it does supply a no args
			// constructor.  This saves debugging later if the class-name is incorrect
			// or does not behave correctly:
			Class<?> c = ReflectUtils.loadClass(className);
			// attempt to create the class, if we cannot with an empty argument
			// then the class is invalid
			Object kit = c.getDeclaredConstructor().newInstance();
			if (!(kit instanceof EditorKit)) {
				throw new IllegalArgumentException("Cannot register class: " + className +
					". It does not extend EditorKit");
			}
			JEditorPane.registerEditorKitForContentType(type, className);
			CONTENT_TYPES.add(type);
		} catch (InvocationTargetException ex) {
			Throwable cause = ex.getCause();
			if (cause instanceof Error error) {
				throw error;
			}
			throw new IllegalArgumentException("Cannot register class: " + className, cause);
		} catch (InstantiationException | NoSuchMethodException ex) {
			throw new IllegalArgumentException("Cannot register class: " + className +
				". Ensure it has Default Constructor.", ex);
        } catch (IllegalAccessException ex) {
            throw new IllegalArgumentException("Cannot register class: " + className, ex);
        } catch (ClassNotFoundException ex) {
            throw new IllegalArgumentException("Cannot register class: " + className, ex);
		} catch (RuntimeException ex) {
			throw new IllegalArgumentException("Cannot register class: " + className, ex);
		}
    }

	/**
	 * Return all the content types supported by this library.  This will be the
	 * content types the bundled grammars declare with {@code type}, and those you registered
	 * @return sorted array of all registered content types
	 */
	public static String[] getContentTypes() {
		String[] types = CONTENT_TYPES.toArray(new String[0]);
		Arrays.sort(types);
		return types;
	}

	/**
	 * Merges the given properties with the configurations for this Object
	 */
	public void setConfig(Properties config) {
		getConfig().putAll(config);
	}

	/**
	 * Sets the given property to the given value.  If the kit is not
	 * initialized,  then calls initKit
	 */
	public void setProperty(String key, String value) {
		getConfig().put(key, value);
	}

	/**
	 * Return the property with the given key.  If the kit is not
	 * initialized,  then calls initKit
	 * Be careful when changing property as the default property may be used
     *
	 * @return value for given key
	 */
	public String getProperty(String key) {
		return getConfig().getString(key);
	}

	/**
	 * Gets the configuration for this Object
	 */
	public Configuration getConfig() {
		if (ownConfig != null) {
			return ownConfig;
		}
		if (syntax == null) {
			return getConfig(this.getClass());
		}
		Configuration config = getConfig(syntax, definition);
		synchronized (DefaultSyntaxKit.class) {
			if (COMPLETIONS_REGISTERED.add(contentType)) {
				CompletionProviders.registerFromConfig(contentType, config);
			}
		}
		return config;
	}

	/**
	 * Returns the Configuration for a bundled grammar: the default configuration (or the configuration of
	 * the grammar its header {@code extends}) overridden by the directives of the grammar's header.
	 */
	public static synchronized Configuration getConfig(String syntaxName) {
		return getConfig(syntaxName, null);
	}

	private static synchronized Configuration getConfig(String syntaxName, RuleLexer.Definition definition) {
		Configuration config = SYNTAX_CONFIGS.get(syntaxName);
		if (config == null) {
			config = buildConfig(syntaxName, definition);
			SYNTAX_CONFIGS.put(syntaxName, config);
		}
		return config;
	}

	/** Builds the configuration of a grammar from its header, without caching it. */
	private static Configuration buildConfig(String syntaxName, RuleLexer.Definition definition) {
		jsyntaxpane.lexers.Header header = headerOf(syntaxName, definition);
		Configuration parent = header.extendsName() == null ? getConfig(DefaultSyntaxKit.class)
			: getConfig(header.extendsName().trim());
		Configuration config = new Configuration("jsyntaxpane/syntaxkits/" + syntaxName.toLowerCase(Locale.ROOT)
			+ "syntaxkit", syntaxName + "SyntaxKit", parent);
		config.putAll(GrammarConfig.compile(header, parent, syntaxName, Locale.getDefault()));
		return config;
	}

	private static jsyntaxpane.lexers.Header headerOf(String syntaxName, RuleLexer.Definition definition) {
		if (definition != null) {
			return definition.header();
		}
		try {
			return RuleLexer.bundled(syntaxName).header();
		} catch (IllegalArgumentException ex) {
			return jsyntaxpane.lexers.Header.EMPTY; // not a bundled grammar
		}
	}

	/**
	 * Returns the Configurations object for a Kit.  Perform lazy creation of a
	 * Configuration object if nothing is created.
	 */
	public static synchronized Configuration getConfig(Class<? extends DefaultSyntaxKit> kit) {
		if (CONFIGS == null) {
			CONFIGS = new WeakHashMap<Class<? extends DefaultSyntaxKit>, Configuration>();
			Configuration defaultConfig = new Configuration(DefaultSyntaxKit.class);
			loadConfig(defaultConfig, DefaultSyntaxKit.class);
			CONFIGS.put(DefaultSyntaxKit.class, defaultConfig);
		}

		if (CONFIGS.containsKey(kit)) {
			return CONFIGS.get(kit);
		} else {
			// recursive call until we read the Super duper DefaultSyntaxKit
			@SuppressWarnings("unchecked")
			Class<? extends DefaultSyntaxKit> superKit = (Class<? extends DefaultSyntaxKit>) kit.getSuperclass();
			Configuration defaults = getConfig(superKit);
			Configuration mine = new Configuration(kit, defaults);
			loadConfig(mine, kit);
			CONFIGS.put(kit, mine);
			CompletionProviders.registerFromConfig(contentTypeOf(kit), mine);
			return mine;
		}
	}

	/** Completion providers for this kit, including a locally supplied grammar's abbreviations. */
	public List<CompletionProvider> getCompletionProviders() {
		if (ownConfig == null) {
			return CompletionProviders.forContentType(getContentType());
		}
		List<CompletionProvider> providers = new ArrayList<>();
		if (!definition.header().abbreviations().isEmpty()) {
			AbbreviationCompletionProvider local = new AbbreviationCompletionProvider();
			definition.header().abbreviations().forEach(local::add);
			providers.add(local);
		}
		if (!definition.header().completionItems().isEmpty()) {
			providers.add(new jsyntaxpane.completion.KeywordCompletionProvider(definition.header().completionItems()));
		}
		providers.addAll(CompletionProviders.withoutGrammarProviders(getContentType()));
		return providers;
	}

	/** Abbreviations for this kit from its completion providers. */
	public Map<String, String> getAbbreviations() {
		return CompletionProviders.abbreviations(getCompletionProviders());
	}

	private static void loadConfig(Configuration conf, Class<? extends EditorKit> kit) {
		String url = kit.getName().replace(".", "/") + "/config";
		Properties p = JarServiceProvider.readProperties(url, Locale.getDefault());
		if (p.size() == 0) {
			// normal for a kit that only inherits its parent's configuration (C++ from C)
			LOG.log(Level.FINE, "no configuration of its own for: {0} (looked for {1}.properties)",
				new Object[]{kit, url});
		} else {
			conf.putAll(p);
		}
	}

	@Override
	public String getContentType() {
		return contentType;
	}

	/**
	 * A new lexer for the content type, for use outside an editor (for example to index files), or null if the
	 * type is not served by a grammar kit. It is not shared with any editor (the kits of a content type share one
	 * lexer, which the editors use on the event dispatch thread); a lexer belongs to one thread at a time.
	 */
	public static Lexer createLexer(String contentType) {
		return JEditorPane.createEditorKitForContentType(contentType) instanceof DefaultSyntaxKit kit
			&& kit.definition != null ? kit.definition.newLexer() : null;
	}

	/** The name of the grammar behind a content type, or null when it is not a grammar kit. */
	public static String syntaxNameOf(String contentType) {
		return JEditorPane.createEditorKitForContentType(contentType) instanceof DefaultSyntaxKit kit ? kit.syntax : null;
	}

	/** Name of the grammar this kit was created for, or null when it was built from a lexer or class. */
	public String getSyntaxName() {
		return syntax;
	}

	private static String contentTypeOf(Class<?> kit) {
		return "text/" + kit.getSimpleName().replace("SyntaxKit", "").toLowerCase();
	}
}