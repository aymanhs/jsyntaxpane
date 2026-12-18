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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.text.JTextComponent;
import jsyntaxpane.Completion;
import jsyntaxpane.CompletionContext;
import jsyntaxpane.CompletionProvider;
import jsyntaxpane.CompletionProviders;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.actions.gui.CompletionDialog;

/**
 * Pops up completions gathered from a list of {@link CompletionProvider}s. If exactly one candidate matches it is
 * inserted without showing the popup.
 *
 * <p>Candidates come from the providers registered for the editor's content type, see
 * {@link CompletionProviders} and {@link CompletionProvider}.
 *
 * @author Ayman Al-Sairafi
 */
public class CompletionAction extends DefaultSyntaxAction {

    private CompletionDialog dlg;

    public CompletionAction() {
        super("COMPLETE");
    }

    protected CompletionAction(String name) {
        super(name);
    }

    /** The providers to ask: those registered for the editor's content type. */
    protected List<CompletionProvider> providersFor(JTextComponent target) {
        return target instanceof JEditorPane pane ? CompletionProviders.forContentType(pane.getContentType()) : List.of();
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (sdoc == null) {
            return;
        }
        CompletionContext ctx = CompletionContext.at(sdoc, dot);
        Set<Completion> all = new LinkedHashSet<>();
        for (CompletionProvider p : providersFor(target)) {
            List<Completion> got;
            try {
                got = p.complete(ctx);
            } catch (RuntimeException ex) {
                Logger.getLogger(CompletionAction.class.getName()).log(Level.WARNING, "Completion provider failed: " + p, ex);
                continue;
            }
            if (got != null) {
                all.addAll(got);
            }
        }
        List<Completion> items = new ArrayList<>(all);
        String prefix = ctx.prefix();
        List<Completion> matches = CompletionDialog.filter(items, prefix);
        if (matches.isEmpty()) {
            return;
        }
        target.select(ctx.prefixStart(), ctx.caret());
        if (matches.size() == 1) {
            CompletionDialog.apply(target, matches.get(0));
            return;
        }
        if (dlg == null) {
            dlg = new CompletionDialog(target);
        }
        dlg.displayFor(prefix, items);
    }
}
