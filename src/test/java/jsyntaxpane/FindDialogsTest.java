package jsyntaxpane;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.DocumentSearchData;
import jsyntaxpane.actions.gui.QuickFindDialog;
import jsyntaxpane.actions.gui.ReplaceDialog;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class FindDialogsTest {

    @Test
    public void quickFindUsesStartupLocale() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            Locale original = Locale.getDefault();
            JFrame frame = new JFrame();
            try {
                JTextArea editor = editor("one");
                frame.add(new JScrollPane(editor));
                frame.setSize(900, 250);
                frame.setVisible(true);
                for (String language : new String[]{"cs", "fr", "es", "pt", "ru"}) {
                    Locale.setDefault(Locale.of(language));
                    ResourceBundle bundle = ResourceBundle.getBundle("jsyntaxpane.Bundle");
                    QuickFindDialog dialog = new QuickFindDialog(editor, DocumentSearchData.getFromEditor(editor));
                    try {
                        dialog.showFor(editor);
                        assertLabel(dialog, bundle.getString("QuickFindDialog.jLabel1.text"));
                        checkbox(dialog, bundle.getString("QuickFindDialog.jChkIgnoreCase.text"));
                        assertTrue(components(dialog, JTextField.class).get(0).isShowing());
                        for (JCheckBox option : components(dialog, JCheckBox.class)) {
                            assertTrue(option.getWidth() >= option.getPreferredSize().width, language + ": " + option.getText());
                        }
                    } finally {
                        dialog.dispose();
                    }
                }
            } finally {
                frame.dispose();
                Locale.setDefault(original);
            }
        });
    }

    @Test
    public void quickFindPresetsCountsAndWrapsMatches() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            JTextArea editor = editor("A.b aXb a.b");
            JScrollPane scroll = new JScrollPane(editor);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS);
            frame.add(scroll);
            frame.setSize(900, 250);
            frame.setVisible(true);
            DocumentSearchData data = DocumentSearchData.getFromEditor(editor);
            data.setPattern("a.b", false, true);
            data.setWrap(false);
            QuickFindDialog dialog = new QuickFindDialog(editor, data);
            try {
                editor.setCaretPosition(0);
                dialog.showFor(editor, true, false);
                JTextField field = components(dialog, JTextField.class).get(0);
                List<JCheckBox> options = components(dialog, JCheckBox.class);
                List<JButton> buttons = components(dialog, JButton.class);
                assertEquals("a.b", field.getText());
                assertEquals("a.b", field.getSelectedText());
                assertTrue(options.get(0).isSelected());
                assertFalse(options.get(1).isSelected());
                assertLabel(dialog, "1/2");
                assertEquals("A.b", editor.getSelectedText());

                Point scrollbar = scroll.getHorizontalScrollBar().getLocationOnScreen();
                assertTrue(dialog.getY() + dialog.getHeight() <= scrollbar.y);

                options.get(1).doClick();
                assertLabel(dialog, "1/3");
                options.get(0).doClick();
                assertLabel(dialog, "1/2");
                assertEquals("aXb", editor.getSelectedText());
                buttons.get(1).doClick();
                assertLabel(dialog, "2/2");
                options.get(2).doClick();
                buttons.get(1).doClick();
                assertLabel(dialog, "1/2");
                buttons.get(0).doClick();
                assertLabel(dialog, "2/2");

                field.setText("[");
                assertFalse(buttons.get(0).isEnabled());
                assertFalse(buttons.get(1).isEnabled());
                field.setText("");
                assertNull(data.getPattern());
                assertLabel(dialog, "0/0");

                data.setPattern("a.b", false, true);
                dialog.escapePressed();
                assertEquals(0, editor.getCaretPosition());
                dialog.showFor(editor);
                assertEquals("a.b", field.getSelectedText());
                assertLabel(dialog, "1/2");
                editor.setDocument(new SyntaxDocument(RuleLexer.bundled("java").newLexer()));
                assertFalse(dialog.isVisible());
            } finally {
                dialog.dispose();
                frame.dispose();
            }
        });
    }

    @Test
    public void replaceDialogSharesSearchOptionsAcrossReopening() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            JTextArea editor = editor("One one");
            frame.add(new JScrollPane(editor));
            frame.setSize(700, 250);
            frame.setVisible(true);
            DocumentSearchData data = DocumentSearchData.getFromEditor(editor);
            data.setPattern("one", false, true);
            data.setWrap(false);
            ReplaceDialog dialog = new ReplaceDialog(editor, data);
            try {
                dialog.setVisible(true);
                ResourceBundle bundle = ResourceBundle.getBundle("jsyntaxpane/Bundle");
                JCheckBox wrap = checkbox(dialog, bundle.getString("ReplaceDialog.jChkWrap.text"));
                JCheckBox regex = checkbox(dialog, bundle.getString("ReplaceDialog.jChkRegex.text"));
                JCheckBox ignoreCase = checkbox(dialog, bundle.getString("ReplaceDialog.jChkIgnoreCase.text"));
                assertFalse(wrap.isSelected());
                assertFalse(regex.isSelected());
                assertTrue(ignoreCase.isSelected());
                assertEquals("one", components(dialog, JComboBox.class).get(0).getSelectedItem());
                wrap.doClick();
                assertTrue(data.isWrap());

                dialog.setVisible(false);
                data.setWrap(false);
                data.setPattern("One", true, false);
                dialog.setVisible(true);
                assertFalse(wrap.isSelected());
                assertTrue(regex.isSelected());
                assertFalse(ignoreCase.isSelected());
                assertEquals("One", components(dialog, JComboBox.class).get(0).getSelectedItem());
                dialog.setVisible(false);
                data.setPattern("", false, false);
                dialog.setVisible(true);
                assertEquals("", components(dialog, JComboBox.class).get(0).getSelectedItem());
            } finally {
                dialog.dispose();
                frame.dispose();
            }
        });
    }

    @Test
    public void quickFindCounterFollowsDocumentAndCaretChanges() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> frame = new AtomicReference<JFrame>();
        AtomicReference<QuickFindDialog> dialog = new AtomicReference<QuickFindDialog>();
        AtomicReference<JTextArea> editor = new AtomicReference<JTextArea>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame window = new JFrame();
                JTextArea text = editor("one one");
                window.add(new JScrollPane(text));
                window.setSize(800, 250);
                window.setVisible(true);
                DocumentSearchData data = DocumentSearchData.getFromEditor(text);
                data.setPattern("one", false, false);
                QuickFindDialog find = new QuickFindDialog(text, data);
                // Window focus is controlled by the desktop, not the test.
                for (WindowFocusListener listener : find.getWindowFocusListeners()) {
                    find.removeWindowFocusListener(listener);
                }
                frame.set(window);
                dialog.set(find);
                editor.set(text);
                find.showFor(text);
                text.setText("one one one");
            });
            SwingUtilities.invokeAndWait(() -> {
                assertLabel(dialog.get(), "0/3");
                editor.get().select(4, 7);
            });
            SwingUtilities.invokeAndWait(() -> assertLabel(dialog.get(), "2/3"));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (dialog.get() != null) dialog.get().dispose();
                if (frame.get() != null) frame.get().dispose();
            });
        }
    }

    @Test
    public void quickFindIgnoresFocusLossBeforeActivationAndFromPreviousOpening() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> frame = new AtomicReference<JFrame>();
        AtomicReference<QuickFindDialog> dialog = new AtomicReference<QuickFindDialog>();
        AtomicReference<WindowFocusListener> listener = new AtomicReference<WindowFocusListener>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame window = new JFrame();
                JTextArea text = editor("one");
                window.add(new JScrollPane(text));
                window.setSize(800, 250);
                window.setVisible(true);
                QuickFindDialog find = new QuickFindDialog(text, DocumentSearchData.getFromEditor(text));
                frame.set(window);
                dialog.set(find);
                find.showFor(text);
                for (java.awt.event.WindowListener windowListener : find.getWindowListeners()) {
                    windowListener.windowDeactivated(new WindowEvent(find, WindowEvent.WINDOW_DEACTIVATED, window));
                }
                assertTrue(find.isVisible());
                WindowFocusListener focusListener = find.getWindowFocusListeners()[0];
                find.removeWindowFocusListener(focusListener);
                listener.set(focusListener);
                focusListener.windowLostFocus(new WindowEvent(find, WindowEvent.WINDOW_LOST_FOCUS, window));
                assertTrue(find.isVisible());

                focusListener.windowGainedFocus(new WindowEvent(find, WindowEvent.WINDOW_GAINED_FOCUS, window));
                find.setFocusableWindowState(false);
                focusListener.windowLostFocus(new WindowEvent(find, WindowEvent.WINDOW_LOST_FOCUS, window));
                find.showFor(text);
            });
            SwingUtilities.invokeAndWait(() -> {
                QuickFindDialog find = dialog.get();
                assertTrue(find.isVisible());
                listener.get().windowGainedFocus(new WindowEvent(find, WindowEvent.WINDOW_GAINED_FOCUS, frame.get()));
                listener.get().windowLostFocus(new WindowEvent(find, WindowEvent.WINDOW_LOST_FOCUS, frame.get()));
            });
            SwingUtilities.invokeAndWait(() -> assertFalse(dialog.get().isVisible()));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (dialog.get() != null) dialog.get().dispose();
                if (frame.get() != null) frame.get().dispose();
            });
        }
    }

    private static JTextArea editor(String text) {
        JTextArea editor = new JTextArea();
        editor.setDocument(new SyntaxDocument(RuleLexer.bundled("java").newLexer()));
        editor.setText(text);
        return editor;
    }

    private static void assertLabel(Container container, String text) {
        List<String> actual = new ArrayList<String>();
        for (JLabel label : components(container, JLabel.class)) {
            actual.add(label.getText());
            if (text.equals(label.getText())) {
                return;
            }
        }
        fail("Missing label: " + text + "; labels: " + actual);
    }

    private static JCheckBox checkbox(Container container, String text) {
        for (JCheckBox box : components(container, JCheckBox.class)) {
            if (text.equals(box.getText())) {
                return box;
            }
        }
        throw new AssertionError("Missing checkbox: " + text);
    }

    private static <T extends Component> List<T> components(Container parent, Class<T> type) {
        List<T> result = new ArrayList<T>();
        collectComponents(parent, type, result);
        return result;
    }

    private static <T extends Component> void collectComponents(Container parent, Class<T> type, List<T> result) {
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) {
                result.add(type.cast(component));
            }
            if (component instanceof Container) {
                collectComponents((Container) component, type, result);
            }
        }
    }
}
