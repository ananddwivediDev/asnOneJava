package com.asnone.parser.lexer;

import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.SourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * ASN.1 lexer (X.680 clause 12).
 * <ul>
 *   <li>Comments: {@code -- ... --} or to end of line, and nested {@code /* ... * /}</li>
 *   <li>Identifiers may contain single hyphens but not {@code --} and may not end with a hyphen</li>
 *   <li>{@code 0..10} is lexed as NUMBER, "..", NUMBER (not as a real number)</li>
 *   <li>cstrings: {@code ""} is an escaped quote; line breaks and surrounding white space are removed</li>
 * </ul>
 * Lexical errors are reported to the collector and the lexer continues, so one run reports all problems.
 */
public final class Lexer {

    private static final String[] SYMBOLS = {
            "::=", "...", "..", "[[", "]]", "{", "}", "(", ")", "[", "]", ",", ";", ".", "|", "^", "<", ">", "@", "!", ":", "-", "&", "*", "="
    };

    private final String src;
    private final String sourceName;
    private final DiagnosticCollector diagnostics;
    private int pos;
    private int line = 1;
    private int col = 1;
    private boolean sawNewline;

    public Lexer(String source, String sourceName, DiagnosticCollector diagnostics) {
        this.src = source;
        this.sourceName = sourceName;
        this.diagnostics = diagnostics;
    }

    public List<Token> tokenize() {
        List<Token> out = new ArrayList<>();
        while (true) {
            skipWhitespaceAndComments();
            if (pos >= src.length()) {
                out.add(new Token(TokenType.EOF, "", loc(), true));
                return out;
            }
            Token t = next();
            if (t != null) out.add(t);
        }
    }

    private SourceLocation loc() {
        return new SourceLocation(sourceName, line, col);
    }

    private char peek(int ahead) {
        int p = pos + ahead;
        return p < src.length() ? src.charAt(p) : '\0';
    }

    private char advance() {
        char c = src.charAt(pos++);
        if (c == '\n') {
            line++;
            col = 1;
            sawNewline = true;
        } else {
            col++;
        }
        return c;
    }

    private void skipWhitespaceAndComments() {
        while (pos < src.length()) {
            char c = peek(0);
            if (Character.isWhitespace(c)) {
                advance();
            } else if (c == '-' && peek(1) == '-') {
                advance();
                advance();
                while (pos < src.length()) {
                    if (peek(0) == '\n' || peek(0) == '\r') break;
                    if (peek(0) == '-' && peek(1) == '-') {
                        advance();
                        advance();
                        break;
                    }
                    advance();
                }
            } else if (c == '/' && peek(1) == '*') {
                SourceLocation start = loc();
                advance();
                advance();
                int depth = 1;
                while (pos < src.length() && depth > 0) {
                    if (peek(0) == '/' && peek(1) == '*') {
                        advance();
                        advance();
                        depth++;
                    } else if (peek(0) == '*' && peek(1) == '/') {
                        advance();
                        advance();
                        depth--;
                    } else {
                        advance();
                    }
                }
                if (depth > 0) {
                    diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNTERMINATED_COMMENT).location(start)
                            .message("Block comment starting here is never closed")
                            .suggestion("Add the closing */").build());
                }
            } else {
                return;
            }
        }
    }

    private Token next() {
        SourceLocation start = loc();
        boolean nl = sawNewline;
        sawNewline = false;
        char c = peek(0);

        if (Character.isLetter(c)) return identifier(start, nl);
        if (Character.isDigit(c)) return number(start, nl);
        if (c == '"') return cstring(start, nl);
        if (c == '\'') return bhstring(start, nl);

        for (String s : SYMBOLS) {
            if (src.startsWith(s, pos)) {
                for (int i = 0; i < s.length(); i++) advance();
                return new Token(TokenType.SYMBOL, s, start, nl);
            }
        }
        advance();
        diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_INVALID_CHARACTER).location(start)
                .message("Character '" + printable(c) + "' is not valid in ASN.1 notation")
                .actual(printable(c)).build());
        return null;
    }

    private Token identifier(SourceLocation start, boolean nl) {
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            char c = peek(0);
            if (Character.isLetterOrDigit(c) || c == '_') {
                sb.append(advance());
            } else if (c == '-' && peek(1) != '-' && (Character.isLetterOrDigit(peek(1)))) {
                sb.append(advance());
            } else {
                break;
            }
        }
        String text = sb.toString();
        if (text.indexOf('_') >= 0) {
            diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_INVALID_IDENTIFIER).location(start)
                    .severity(com.asnone.diagnostics.Severity.WARNING)
                    .message("Identifier '" + text + "' contains '_', which X.680 does not allow")
                    .suggestion("Use '-' instead of '_'").build());
        }
        return new Token(TokenType.IDENTIFIER, text, start, nl);
    }

    private Token number(SourceLocation start, boolean nl) {
        StringBuilder sb = new StringBuilder();
        while (Character.isDigit(peek(0))) sb.append(advance());
        boolean real = false;
        if (peek(0) == '.' && Character.isDigit(peek(1))) {
            real = true;
            sb.append(advance());
            while (Character.isDigit(peek(0))) sb.append(advance());
        }
        if ((peek(0) == 'e' || peek(0) == 'E')
                && (Character.isDigit(peek(1)) || ((peek(1) == '-' || peek(1) == '+') && Character.isDigit(peek(2))))) {
            real = true;
            sb.append(advance());
            if (peek(0) == '-' || peek(0) == '+') sb.append(advance());
            while (Character.isDigit(peek(0))) sb.append(advance());
        }
        return new Token(real ? TokenType.REAL : TokenType.NUMBER, sb.toString(), start, nl);
    }

    private Token cstring(SourceLocation start, boolean nl) {
        advance(); // opening quote
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= src.length()) {
                diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNTERMINATED_STRING).location(start)
                        .message("String literal is not closed before end of file")
                        .suggestion("Add the closing \"").build());
                break;
            }
            char c = advance();
            if (c == '"') {
                if (peek(0) == '"') {
                    advance();
                    sb.append('"');
                    continue;
                }
                break;
            }
            if (c == '\n' || c == '\r') {
                // X.680 12.14: remove white space adjacent to a line break
                while (sb.length() > 0 && (sb.charAt(sb.length() - 1) == ' ' || sb.charAt(sb.length() - 1) == '\t')) {
                    sb.setLength(sb.length() - 1);
                }
                while (pos < src.length() && Character.isWhitespace(peek(0)) && peek(0) != '"') advance();
                continue;
            }
            sb.append(c);
        }
        return new Token(TokenType.CSTRING, sb.toString(), start, nl);
    }

    private Token bhstring(SourceLocation start, boolean nl) {
        advance();
        StringBuilder sb = new StringBuilder();
        while (pos < src.length() && peek(0) != '\'') {
            char c = advance();
            if (!Character.isWhitespace(c)) sb.append(c);
        }
        if (pos >= src.length()) {
            diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNTERMINATED_STRING).location(start)
                    .message("Binary/hex string is not closed (expected 'B or 'H)").build());
            return new Token(TokenType.HSTRING, sb.toString(), start, nl);
        }
        advance(); // closing quote
        char kind = pos < src.length() ? advance() : '\0';
        String body = sb.toString();
        if (kind == 'B') {
            if (!body.matches("[01]*")) {
                diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_INVALID_LITERAL).location(start)
                        .message("Binary string '" + body + "'B may only contain 0 and 1").actual(body).build());
            }
            return new Token(TokenType.BSTRING, body, start, nl);
        }
        if (kind == 'H') {
            if (!body.matches("[0-9A-F]*")) {
                diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_INVALID_LITERAL).location(start)
                        .message("Hex string '" + body + "'H may only contain 0-9 and upper-case A-F").actual(body).build());
            }
            return new Token(TokenType.HSTRING, body.toUpperCase(), start, nl);
        }
        diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_INVALID_LITERAL).location(start)
                .message("Quoted string '" + body + "' must be followed by B (binary) or H (hex)")
                .actual(kind == '\0' ? "end of file" : String.valueOf(kind)).build());
        return new Token(TokenType.HSTRING, body, start, nl);
    }

    private static String printable(char c) {
        return c < 0x20 || c > 0x7E ? String.format("U+%04X", (int) c) : String.valueOf(c);
    }
}
