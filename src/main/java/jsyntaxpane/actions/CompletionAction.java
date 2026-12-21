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
package jsyntaxpane.actions;

import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import jsyntaxpane.Completion;
import jsyntaxpane.CompletionContext;
import jsyntaxpane.CompletionProvider;
import jsyntaxpane.CompletionProviders;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.actions.gui.CompletionPopup;
import jsyntaxpane.util.Configuration;

/**
 * Shows completions from the providers registered for the editor's content type (see {@link CompletionProviders}
 * and {@link CompletionProvider}) in a popup that does not take the focus. If, when invoked by its key, exactly
 * one candidate matches, it is inserted without a popup.
 *
 * <p>Config: {@code TriggerChars} (e.g. {@code Action.complete.TriggerChars = .}) opens the popup
 * automatically after one of those characters is typed.
 *
 * @author Ayman Al-Sairafi
 */
public class CompletionAction extends DefaultSyntaxAction {

    private CompletionPopup popup;
    private String triggerChars = "";
    private final KeyAdapter trigger = new KeyAdapter() {
        @Override
        public void keyTyped(KeyEvent e) {
            if (!triggerChars.isEmpty() && triggerChars.indexOf(e.getKeyChar()) >= 0
                    && e.getSource() instanceof JTextComponent target && !e.isConsumed()) {
                // after the typed character has been inserted
                SwingUtilities.invokeLater(() -> run(target, ActionUtils.getSyntaxDocument(target),
                        target.getCaretPosition(), true));
            }
        }
    };

    public CompletionAction() {
        super("COMPLETE");
    }

    protected CompletionAction(String name) {
        super(name);
    }

    @Override
    public void install(JEditorPane editor, Configuration config, String name) {
        super.install(editor, config, name);
        if (!triggerChars.isEmpty()) {
            editor.addKeyListener(trigger);
        }
    }

    @Override
    public void deinstall(JEditorPane editor) {
        editor.removeKeyListener(trigger);
        if (popup != null) {
            popup.close();
        }
    }

    /** Characters that open the popup as soon as they are typed (none by default). */
    public void setTriggerChars(String chars) {
        triggerChars = chars == null ? "" : chars;
    }

    /** The providers to ask: those registered for the editor's content type. */
    protected List<CompletionProvider> providersFor(JTextComponent target) {
        if (target instanceof JEditorPane pane) {
            return pane.getEditorKit() instanceof DefaultSyntaxKit kit
                    ? kit.getCompletionProviders() : CompletionProviders.forContentType(pane.getContentType());
        }
        return List.of();
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        run(target, sdoc, dot, false);
    }

    private void run(JTextComponent target, SyntaxDocument sdoc, int dot, boolean auto) {
        if (sdoc == null || dot > sdoc.getLength()) {
            return;
        }
        CompletionContext ctx = CompletionContext.at(sdoc, dot);
        Set<Completion> now = new LinkedHashSet<>();
        List<CompletableFuture<List<Completion>>> pending = new ArrayList<>();
        for (CompletionProvider p : providersFor(target)) {
            try {
                CompletableFuture<List<Completion>> f = p.completeAsync(ctx);
                if (f.isDone() && !f.isCompletedExceptionally()) {
                    List<Completion> got = f.getNow(null);
                    if (got != null) {
                        now.addAll(got);
                    }
                } else if (!f.isDone()) {
                    pending.add(f);
                }
            } catch (RuntimeException ex) {
                Logger.getLogger(CompletionAction.class.getName()).log(Level.WARNING, "Completion provider failed: " + p, ex);
            }
        }
        if (target instanceof JEditorPane pane && jsyntaxpane.outline.SymbolSource.of(pane) != null) {
            // names declared in other files, unless a provider already offers the name
            Set<String> labels = new java.util.HashSet<>();
            now.forEach(c -> labels.add(c.label()));
            try {
                for (Completion c : jsyntaxpane.outline.SymbolSource.of(pane).completions(pane, ctx.prefix())) {
                    if (labels.add(c.label())) {
                        now.add(c);
                    }
                }
            } catch (RuntimeException ex) {
                Logger.getLogger(CompletionAction.class.getName()).log(Level.WARNING, "Symbol completion failed", ex);
            }
        }
        if (popup == null) {
            popup = new CompletionPopup(target);
        }
        List<Completion> items = new ArrayList<>(now);
        if (pending.isEmpty()) {
            List<Completion> matches = CompletionPopup.filter(items, ctx.prefix());
            if (matches.isEmpty()) {
                popup.close();
            } else if (matches.size() == 1 && !auto) {
                popup.close();
                target.select(ctx.prefixStart(), ctx.caret());
                CompletionPopup.apply(target, matches.get(0));
            } else {
                popup.open(ctx.prefixStart(), items);
            }
            return;
        }
        int token = popup.open(ctx.prefixStart(), items);
        for (CompletableFuture<List<Completion>> f : pending) {
            f.whenComplete((list, ex) -> SwingUtilities.invokeLater(() -> {
                if (ex != null) {
                    Logger.getLogger(CompletionAction.class.getName()).log(Level.WARNING, "Completion provider failed", ex);
                } else {
                    popup.addItems(token, list);
                }
            }));
        }
    }
}
