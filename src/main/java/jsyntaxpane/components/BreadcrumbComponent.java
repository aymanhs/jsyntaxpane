/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.Configuration;

/**
 * Docks a {@link BreadcrumbBar} above or below the editor, in the place of its scroll pane, and puts the
 * scroll pane back when removed. Toggle it with the {@code toggle-breadcrumbs} action. {@code
 * Breadcrumbs.Position} is {@code top} (the default) or {@code bottom}. It needs the same layouts as
 * {@link OutlineComponent}.
 */
public class BreadcrumbComponent implements SyntaxComponent {
    private static final Logger LOG = Logger.getLogger(BreadcrumbComponent.class.getName());
    private boolean bottom;
    private BreadcrumbBar bar;
    private JPanel holder;

    @Override
    public void config(Configuration config) {
        bottom = "bottom".equalsIgnoreCase(config.getString("Breadcrumbs.Position", "top"));
    }

    @Override
    public void install(JEditorPane editor) {
        JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, editor);
        Container parent = scroll == null ? null : scroll.getParent();
        if (parent == null) {
            LOG.warning("The breadcrumbs need the editor in a scroll pane that is in a container");
            return;
        }
        holder = new JPanel(new BorderLayout());
        if (!OutlineSupport.swap(parent, scroll, holder)) {
            LOG.warning("The breadcrumbs cannot be docked in a " + parent.getLayout().getClass().getSimpleName());
            holder = null;
            return;
        }
        bar = new BreadcrumbBar(editor);
        holder.add(scroll, BorderLayout.CENTER);
        holder.add(bar, bottom ? BorderLayout.SOUTH : BorderLayout.NORTH);
    }

    @Override
    public void deinstall(JEditorPane editor) {
        if (holder == null) {
            return;
        }
        Container parent = holder.getParent();
        Component content = ((BorderLayout) holder.getLayout()).getLayoutComponent(BorderLayout.CENTER);
        holder.removeAll();
        if (parent != null && content != null) {
            OutlineSupport.swap(parent, holder, content);
        }
        bar.dispose();
        bar = null;
        holder = null;
    }

    /** The bar while docked, else null. */
    public BreadcrumbBar getBar() {
        return bar;
    }
}
