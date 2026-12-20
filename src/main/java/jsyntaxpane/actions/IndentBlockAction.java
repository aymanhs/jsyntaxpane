/*
 * Copyright 2009 Stefan Bechtold (stefan.bechtold@googlemail.com)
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
import javax.swing.text.JTextComponent;

import jsyntaxpane.SyntaxDocument;

/**
 * Enter in a language whose blocks are set by indentation: the new line keeps the indent of the current one,
 * plus one level if the line (ignoring a trailing comment) ends with an opener such as {@code :}. The openers
 * come from the grammar's {@code blocks indent} directive.
 */
public class IndentBlockAction extends DefaultSyntaxAction {

    private java.util.List<String> openers = java.util.List.of(":");

    /** Sets the openers from a space separated list of quoted strings. */
    public void setOpeners(String value) {
        java.util.List<String> found = new java.util.ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\"]*)\"").matcher(value);
        while (m.find()) {
            found.add(m.group(1));
        }
        openers = found.isEmpty() ? java.util.List.of(":") : found;
    }

    private boolean opens(String code) {
        String t = code.stripTrailing();
        return openers.stream().anyMatch(t::endsWith);
    }

    /**
     * creates new IndentBlockAction.
     */
    public IndentBlockAction() {
        super("INDENTBLOCK");
    }

    /**
     * {@inheritDoc}
     * @param e 
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        JTextComponent target = getTextComponent(e);
        if (target != null) {
            SyntaxDocument sDoc = ActionUtils.getSyntaxDocument(target);
            int pos = target.getCaretPosition();
            int start = sDoc.getParagraphElement(pos).getStartOffset();
            String line = ActionUtils.getLine(target);
            String lineToPos = line.substring(0, pos - start);
            String prefix = ActionUtils.getIndent(line);
            if (opens(lineToPos)) {
                prefix += ActionUtils.getTab(target);
            } else {
                String noComment = sDoc.getUncommentedText(start, pos); // skip EOL comments

                if (opens(noComment)) {
                    prefix += ActionUtils.getTab(target);
                }
            }
            target.replaceSelection("\n" + prefix);
        }
    }
}
