/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.syntaxkits;

import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.lexers.KotlinLexer;

public class KotlinSyntaxKit extends DefaultSyntaxKit {
    public KotlinSyntaxKit() {
        super(new KotlinLexer());
    }
}
