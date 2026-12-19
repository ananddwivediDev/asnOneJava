package com.asnone.parser.lexer;

/** Lexical token categories of X.680 clause 12. */
public enum TokenType {
    /** typereference, valuereference, identifier, modulereference or reserved word. */
    IDENTIFIER,
    /** Non-negative integer literal. */
    NUMBER,
    /** realnumber literal, e.g. 3.14 or 1e10. */
    REAL,
    /** cstring "...". */
    CSTRING,
    /** bstring '0101'B (text holds the bits). */
    BSTRING,
    /** hstring 'A0F'H (text holds the hex digits). */
    HSTRING,
    /** Punctuation: ::= ... .. [[ ]] { } ( ) [ ] , ; . | ^ &lt; @ ! : - &amp; */
    SYMBOL,
    EOF
}
