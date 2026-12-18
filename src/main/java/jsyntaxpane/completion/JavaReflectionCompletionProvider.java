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

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import jsyntaxpane.Completion;
import jsyntaxpane.CompletionContext;
import jsyntaxpane.CompletionProvider;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jsyntaxpane.util.ReflectUtils;

/**
 * Proof-of-concept member completion for Java using reflection. After {@code Name.} it offers the members of the
 * class {@code Name} (looked up in {@code java.lang}, {@code java.util} and any configured {@code Packages}); if
 * {@code Name} is instead a variable declared as {@code Type Name} earlier in the document, it offers the public
 * members of {@code Type}. No parsing, no type inference, only classes already on the classpath: a starting point
 * for a real provider, not a replacement for one.
 */
public class JavaReflectionCompletionProvider implements CompletionProvider {

    private static final Pattern RECEIVER = Pattern.compile("([A-Za-z_$][\\w$]*)\\.$");
    private final List<String> packages = new ArrayList<>(ReflectUtils.DEFAULT_PACKAGES);

    /** Comma separated extra packages to search for simple class names. */
    public void setPackages(String csv) {
        for (String p : csv.split("\\s*,\\s*")) {
            if (!p.isEmpty() && !packages.contains(p)) {
                packages.add(p);
            }
        }
    }

    @Override
    public List<Completion> complete(CompletionContext ctx) {
        Matcher m = RECEIVER.matcher(ctx.textBeforePrefix(128));
        if (!m.find()) {
            return List.of();
        }
        String name = m.group(1);
        boolean staticOnly = true;
        Class<?> type = ReflectUtils.findClass(name, packages);
        if (type == null) {
            type = declaredTypeOf(name, ctx);
            staticOnly = false;
        }
        if (type == null) {
            return List.of();
        }
        List<Member> members = new ArrayList<>();
        if (staticOnly) {
            ReflectUtils.addStaticMethods(type, members);
            ReflectUtils.addStaticFields(type, members);
        } else {
            ReflectUtils.addMethods(type, members);
            ReflectUtils.addFields(type, members);
        }
        List<Completion> result = new ArrayList<>(members.size());
        for (Member member : members) {
            result.add(toCompletion(member));
        }
        return result;
    }

    private Class<?> declaredTypeOf(String variable, CompletionContext ctx) {
        Matcher m = Pattern.compile("\\b([A-Z][\\w$]*)(?:<[^>;()]*>)?\\s+" + Pattern.quote(variable) + "\\b\\s*[=;,:)]")
                .matcher(ctx.text());
        return m.find() ? ReflectUtils.findClass(m.group(1), packages) : null;
    }

    private static Completion toCompletion(Member member) {
        if (member instanceof Method method) {
            // shown as name(Type, Type); inserted as name(<Type name>, <Type name>) with a tab-stop per argument
            return new Completion(ReflectUtils.getJavaCallString(method), callTemplate(method.getName(), method.getParameters()),
                    method.getReturnType().getSimpleName(), true);
        } else if (member instanceof Constructor<?> c) {
            return new Completion(ReflectUtils.getJavaCallString(c),
                    callTemplate(c.getDeclaringClass().getSimpleName(), c.getParameters()), null, true);
        } else {
            Field f = (Field) member;
            String detail = f.getType().getSimpleName() + (Modifier.isStatic(f.getModifiers()) ? " (static)" : "");
            return new Completion(f.getName(), f.getName(), detail);
        }
    }

    /** {@code name(#{p:Type arg}, ...)}: parameter names are real only if the class was compiled with -parameters. */
    private static String callTemplate(String name, java.lang.reflect.Parameter[] params) {
        StringBuilder sb = new StringBuilder(name).append('(');
        for (int i = 0; i < params.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append("#{p:").append(params[i].getType().getSimpleName()).append(' ').append(params[i].getName()).append('}');
        }
        return sb.append(')').toString();
    }
}
