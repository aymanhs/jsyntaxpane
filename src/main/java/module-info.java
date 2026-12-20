open module io.github.aymanhs.jsyntaxpane {
    requires transitive java.desktop;
    requires java.logging;
    requires java.scripting;
    requires transitive java.xml;
    requires static com.formdev.flatlaf;

    exports jsyntaxpane;
    exports jsyntaxpane.actions;
    exports jsyntaxpane.actions.gui;
    exports jsyntaxpane.completion;
    exports jsyntaxpane.components;
    exports jsyntaxpane.fold;
    exports jsyntaxpane.lexers;
    exports jsyntaxpane.outline;
    exports jsyntaxpane.syntaxkits;
    exports jsyntaxpane.util;
    exports jsyntaxpane.workspace;
}
