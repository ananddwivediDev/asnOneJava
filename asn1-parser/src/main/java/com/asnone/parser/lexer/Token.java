package com.asnone.parser.lexer;

import com.asnone.diagnostics.SourceLocation;

/**
 * A lexical token.
 *
 * @param type      category
 * @param text      token text (for strings: the decoded content)
 * @param location  start position
 * @param newlineBefore true if a line break separates this token from the previous one (used for error recovery)
 */
public record Token(TokenType type, String text, SourceLocation location, boolean newlineBefore) {

    public boolean is(String symbolOrWord) {
        return (type == TokenType.SYMBOL || type == TokenType.IDENTIFIER) && text.equals(symbolOrWord);
    }

    public boolean isIdentifier() {
        return type == TokenType.IDENTIFIER;
    }

    /** typereference / modulereference: starts with an upper-case letter. */
    public boolean isUpperIdentifier() {
        return type == TokenType.IDENTIFIER && Character.isUpperCase(text.charAt(0));
    }

    /** valuereference / identifier: starts with a lower-case letter. */
    public boolean isLowerIdentifier() {
        return type == TokenType.IDENTIFIER && Character.isLowerCase(text.charAt(0));
    }

    @Override
    public String toString() {
        return switch (type) {
            case EOF -> "end of file";
            case CSTRING -> "string \"" + text + "\"";
            case BSTRING -> "'" + text + "'B";
            case HSTRING -> "'" + text + "'H";
            default -> "'" + text + "'";
        };
    }
}
