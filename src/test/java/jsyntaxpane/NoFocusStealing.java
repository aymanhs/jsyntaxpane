/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.awt.AWTEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Registered for every test class (see {@code junit-platform.properties}): windows that tests open must not
 * take the keyboard focus from whoever is working while the build runs, as their keys would go into the test.
 * A window is told not to ask for focus just before it is first shown, which is when its peer is created.
 * Windows a test class leaves open are closed after it, so they cannot pile up on the desktop or disturb the
 * next class.
 */
@SuppressWarnings("exports")
public class NoFocusStealing implements BeforeAllCallback, AfterAllCallback {
    private static boolean installed;

    @Override
    public void beforeAll(ExtensionContext context) {
        install();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        if (!installed) {
            return;
        }
        try {
            SwingUtilities.invokeAndWait(() -> {
                for (Window window : Window.getWindows()) {
                    window.dispose();
                }
            });
        } catch (Exception | LinkageError ex) {
            // tidying up must never fail a test class
        }
    }

    private static synchronized void install() {
        if (installed || GraphicsEnvironment.isHeadless()) {
            return;
        }
        installed = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event instanceof HierarchyEvent h && (h.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0
                    && h.getComponent() instanceof Window window) {
                window.setAutoRequestFocus(false);
                window.setFocusableWindowState(false);
            }
        }, AWTEvent.HIERARCHY_EVENT_MASK);
    }
}
