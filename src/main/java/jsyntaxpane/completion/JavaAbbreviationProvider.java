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
package jsyntaxpane.completion;

import jsyntaxpane.AbbreviationCompletionProvider;

/**
 * Example: the Java (and Groovy) abbreviations, as code. {@code #{p:text}} marks a placeholder with default text.
 * Register it for a content type to get Tab expansion, F8 listing and popup completion:
 * {@code CompletionProviders.register("text/java", new JavaAbbreviationProvider())}.
 */
public class JavaAbbreviationProvider extends AbbreviationCompletionProvider {

    public JavaAbbreviationProvider() {
        add("pu", "public ");
        add("pr", "private ");
        add("st", "static ");
        add("cl", "class #{p:TheClass} {\n}");
        add("St", "String");
        add("In", "Integer");
        add("Bo", "Boolean ");
        add("bo", "boolean ");
        add("fl", "float");
        add("ch", "char ");
        add("wh", "while");
        add("ex", "extends");
        add("im", "implements");
        add("Ex", "Exception ");
        add("en", "enum #{p:TheEnum} {\n}");
        add("re", "return");
        add("df", "default:");
        add("cs", "case #{p:value}:\n    break;");
        add("sw", "switch(#{p:expr}){\n    case 1:\n        break;\n}");
        add("iof", "instanceof");
        add("trc", "try {\n    #{p:statements;}\n} catch (Exception e) {\n}");
        add("th", "throw");
        add("thn", "throw new");
        add("ths", "throws ");
        add("fori", "for (int #{p:i} = #{p:0}; #{p:i} < #{p:n}; #{p:i} += #{p:1}) {\n    #{p:}\n}");
        add("fore", "for (#{p:Object} #{p:item} : #{p:items}) {\n    #{p:}\n}");
        add("ife", "if(#{p:condition}) {\n    // When true\n} else {\n    // when false\n}");
        add("iff", "if(#{p:condition}) {\n    // When true\n}");
        add("sout", "System.out.println(\"#{p:text}\");");
        add("serr", "System.err.println(\"#{p:Error text}\");");
        add("psvm", "public static void main(String[] args) {\n    #{p:}\n}");
        add("psfs", "public static final String #{p:CONST} = \"\";");
        add("psfi", "public static final int #{p:CONST} = 0;");
        add("psfb", "public static final boolean #{p:CONST} = true;");
        add("Psfs", "private static final String #{p:CONST} = \"\";");
        add("Psfi", "private static final int #{p:CONST} = 0;");
        add("IAE", "IllegalArgumentException");
        add("/*", "/* #{p:} */");
        add("/**", "/**\n * #{p:}\n */");
    }
}
