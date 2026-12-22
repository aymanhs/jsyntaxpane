# How the lexer works

For people who write a lexer in Java, or who want to know why a grammar behaves or performs the way it does.
Writing a grammar needs none of this: see [SYNTAX.md](SYNTAX.md).

## The pieces

| Piece | Role |
|---|---|
| `Lexer` | `parse(Segment, int, List<Token>)`: all tokens of a text. The only thing a lexer must implement. |
| `IncrementalLexer` | optional: can restart in the middle of a text from a saved state |
| `LineLexer` | base class for a hand-written incremental lexer: one line in, one state out |
| `RuleLexer` | the lexer behind every `.syntax` file; `RuleLexer.Definition` is the immutable compiled grammar |
| `SyntaxDocument` | owns the token list and re-lexes after every edit |
| `Token` | an immutable record: `type, start, length, pairValue, kind, symbolFlags` |

Everything else (painting, bracket matching, outline, folding, completion, minimap) reads the document's tokens.
No component re-lexes text itself.

## Tokens

A token has a `TokenType` (colour), an optional `kind` (a language subtype, styled and matched by name), a `pairValue`
(positive for an opener, negative for its closer, zero when unpaired) and `symbolFlags` (definition, reference,
function, class hints; bits 4-7 free). Tokens never overlap and need not cover the text: gaps are plain text
(`-> skip`). Tokens never span a line in `RuleLexer`; multi-line constructs are states, not long tokens.

## RuleLexer

A grammar compiles to a map of states, each an ordered list of rules. The lexer state at any point is a stack of
frames (state name, brace balance, saved arguments) plus the previous significant token's type and kind, kept only
if some rule has an `after`/`unless after` condition. It is immutable and has `equals`, so it can be saved and compared.

Lexing a line, at each position:

1. take the rules of the current state that can start with this character. At compile time every state gets a
   table per ASCII character (`Dispatch.ascii`), built from `FirstSet`, a conservative first-character analysis of each regex;
   other characters use the full rule list. The analysis may only skip a rule, never choose one, and anything it does
   not understand means "any character".
2. try those rules in order; **the first that matches wins**. The kinds of rule, cheapest first:
   - a literal: `regionMatches`;
   - `word` / `words`: one identifier scan, then a hash probe in an allocation-free `WordSet` (optionally case-folding);
   - a regex shaped like a run of single-character atoms (`[A-Za-z_]\w*`, `[ \t]+`): `RunMatcher`, deterministic and
     equal to `lookingAt` without the regex engine;
   - `ident(?=\s*\()`-like lookahead rules: `LookaheadGuard` answers "no match possible" cheaply, and only
     "maybe" falls through to the real regex;
   - any other regex: `Matcher.lookingAt` on a reused matcher (one per rule, repointed at each line).
3. apply the rule's action to the stack (`enter`, `pop`, `switch`, balanced enter, `retry`) and emit the token.
   Empty matches are rejected. Text no rule matches becomes one unstyled run.
4. at the end of the line, `eol` rules of the current state fire (after the others, subject to their conditions), repeatedly if they pop.

The stack is copied only when a rule changes it. The state at the end of a line is the state at the start of the next.

Costs to keep in mind when writing rules: order matters for speed as well as meaning (put the common cases first);
prefer `words` to an alternation; keep regexes simple and possessive (`*+`, `++`) because Java regex has no timeout;
a rule with an unbounded lookahead makes the token depend on distant text and defeats incremental lexing.

## Incremental lexing

`SyntaxDocument` keeps the token list and, for an `IncrementalLexer`, a sorted list of **safe points**: offsets
between tokens (the first one on each line, for `RuleLexer` and `LineLexer`) paired with the lexer state there.
The contract: lexing from a safe point with its state yields exactly the tokens a lex from the start would yield
after that offset.

After an edit that replaced `removed` characters by `inserted` ones:

1. back up two lines before the edit and restart at the nearest earlier safe point;
2. lex forward, collecting new tokens and safe points;
3. past the edit, stop at the first safe point whose `(offset - delta, state)` equals an old one
   (`delta = inserted - removed`): everything after is unchanged, moved by `delta`;
4. splice the new tokens in and shift the tail's offsets by `delta`.

It falls back to a full lex for lexers that are not incremental, edits larger than half the document (min 4096
characters) and any exception. A plain `Lexer` therefore always works; incremental is purely a speed option.
Measured on 100k lines of Java: an edit near the start about 14 ms, in the middle about 9 ms, at the end under 0.01 ms
(a full lex is 50-65 ms). `IncrementalLexingTest` fuzzes random edits against a full lex for every lexer.

## Writing a lexer in Java

**Whole text** (fine up to a few thousand lines): implement `Lexer.parse`, adding tokens with absolute offsets.
Register it with `DefaultSyntaxKit.registerContentType(type, className)`, or hand it to a kit:
`new DefaultSyntaxKit(lexer)`.

**Large documents:** extend `LineLexer`. `lexLine(text, start, end, state, out)` lexes one line and returns the state for the
next. The state must capture everything the next line needs and implement `equals` (a `Boolean`, enum or record does).
`initialState()` defaults to `null`.

```java
class MyLexer extends LineLexer {
    protected Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out) {
        boolean inComment = Boolean.TRUE.equals(state);
        // ... out.accept(new Token(type, from, length)) for the characters in [start, end) ...
        return inComment;
    }
}
```

**A grammar in Java**, with the same engine as a `.syntax` file:

```java
RuleLexer.Builder language = RuleLexer.builder("CODE");
RuleLexer.StateBuilder code = language.state("CODE");
code.word("if", TokenType.KEYWORD);
code.regex("[A-Za-z_]\\w*", TokenType.IDENTIFIER);
code.otherwise(TokenType.DEFAULT);
editor.setEditorKit(new DefaultSyntaxKit(language.build().newLexer()));
```

**A token with a kind or hints:**

```java
new Token(TokenType.IDENTIFIER, start, length, (byte) 0, (short) 1,
          (byte) (Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION));
```

## Outline, folding and the rest

`Lexer.outline()` and `Lexer.fold()` return the `outline` and `fold` specs of a grammar (null for none); the document builds
the outline tree and the fold model from its tokens, lazily, and drops them on every edit. See [OUTLINE.md](OUTLINE.md)
and [FOLDING.md](FOLDING.md). Completion providers, the minimap and the pair matcher read tokens the same way.

## Checking a change

- `GrammarTest` states what each bundled grammar produces for small snippets.
- `LexerGoldenTest` feeds hostile input (CRLF, lone CR, unterminated constructs, Unicode) to every lexer.
- `./lexer-golden record FILE` before and `./lexer-golden check FILE` after a grammar change shows whether token output
  changed over every tracked file (keep HEAD fixed between the two).
- `./benchmark-lexer` measures full scans and incremental edits, each checked against a full scan. See [DEVELOPMENT.md](DEVELOPMENT.md).
