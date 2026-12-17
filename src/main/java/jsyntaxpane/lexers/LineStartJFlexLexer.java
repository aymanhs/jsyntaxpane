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
package jsyntaxpane.lexers;

/**
 * An {@link IncrementalJFlexLexer} whose rules may use {@code ^}. When a lexing
 * run restarts in the middle of a document the lexer is told whether the restart
 * offset is at the start of a line, and safe points record that, so a restart is
 * resynchronised only with a safe point that had the same line-start status.
 *
 * <p>The generated lexer must expose JFlex's {@code zzAtBOL}:
 * <pre>
 * %extends LineStartJFlexLexer
 * %{
 *     {@literal @}Override protected void setAtLineStart(boolean b) { zzAtBOL = b; }
 * %}
 * </pre>
 */
public abstract class LineStartJFlexLexer extends IncrementalJFlexLexer {
    @Override
    protected final boolean usesLineStart() {
        return true;
    }

    @Override
    protected abstract void setAtLineStart(boolean atLineStart);
}
