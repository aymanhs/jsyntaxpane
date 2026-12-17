package jsyntaxpane;

import java.lang.reflect.Method;
import java.util.List;
import javax.swing.JEditorPane;

/** Reads the extra caret offsets through the package-private test hook. */
final class MultiCaretSupportAccess {
    private MultiCaretSupportAccess() {
    }

    @SuppressWarnings("unchecked")
    static List<Integer> extras(JEditorPane editor) throws Exception {
        Class<?> type = Class.forName("jsyntaxpane.components.MultiCaretSupport");
        for (var l : editor.getKeyListeners()) {
            if (type.isInstance(l)) {
                Method m = type.getDeclaredMethod("extraOffsets");
                m.setAccessible(true);
                return (List<Integer>) m.invoke(l);
            }
        }
        return List.of();
    }
}
