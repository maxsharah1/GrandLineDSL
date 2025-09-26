package lox;

import static lox.TokenType.*;
import java.util.List;

class GrandLineParser {
    private static class ParseError extends RuntimeException {
    }

    private final List<Token> tokens;
    private int current = 0;

    GrandLineParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    // Entry: parse ONE expression then EOF
    Expr parse() {
        try {
            Expr expr = expression();
            consume(EOF, "Expect end of input after expression.");
            return expr;
        } catch (ParseError e) {
            return null;
        }
    }

    // expression → mini_term ( ( "+" | "<-" ) mini_term )* ;
    private Expr expression() {
        Expr expr = miniTerm();
        while (match(PLUS, LEFT_ARROW)) {
            Token operator = previous();
            Expr right = miniTerm();
            expr = new Expr.Binary(expr, operator, right);
        }
        return expr;
    }

    // mini_term → flow | "(" expression ")" ;
    private Expr miniTerm() {
        if (match(LEFT_SQUARE))
            return flow();
        if (match(LEFT_PAREN)) {
            Expr e = expression();
            consume(RIGHT_PAREN, "Expect ')' after expression.");
            return new Expr.Grouping(e);
        }
        throw error(peek(), "Expect a flow like [mu~sigma]@M or '(' expression ')'.");
    }

    // flow → "[" NUMBER "~" NUMBER "]" "@" NUMBER ;
    private Expr flow() {
        Token mu = consume(NUMBER, "Expect mean (number) after '['.");
        consume(TILDE, "Expect '~' after mean.");
        Token sigma = consume(NUMBER, "Expect sigma (number) after '~'.");
        consume(RIGHT_SQUARE, "Expect ']' after sigma.");
        consume(AT, "Expect '@' after ']'.");
        Token mag = consume(NUMBER, "Expect magnitude (number) after '@'.");
        return new Expr.Flow(mu, sigma, mag);
    }

    // --- helpers (CI-style) ---
    private boolean match(TokenType... types) {
        for (TokenType type : types) {
            if (check(type)) {
                advance();
                return true;
            }
        }
        return false;
    }

    private Token consume(TokenType type, String message) {
        if (check(type))
            return advance();
        throw error(peek(), message);
    }

    private boolean check(TokenType type) {
        if (isAtEnd())
            return type == EOF; // <-- accept EOF explicitly
        return peek().type == type;
    }

    private Token advance() {
        if (!isAtEnd())
            current++;
        return previous();
    }

    private boolean isAtEnd() {
        return peek().type == EOF;
    }

    private Token peek() {
        return tokens.get(current);
    }

    private Token previous() {
        return tokens.get(current - 1);
    }

    private ParseError error(Token token, String message) {
        Lox.error(token, message);
        return new ParseError();
    }
}