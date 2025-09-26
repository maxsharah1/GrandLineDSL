package lox;

import static lox.TokenType.*;
import java.util.List;
import java.util.ArrayList;

class GrandLineParser {
    private static class ParseError extends RuntimeException {
    }

    private final List<Token> tokens;
    private int current = 0;

    GrandLineParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    // Parse many statements: program → statement* EOF
    List<Expr> parseProgram() {
        List<Expr> stmts = new ArrayList<>();
        try {
            while (!isAtEnd()) {
                stmts.add(statement());
            }
            return stmts;
        } catch (ParseError e) {
            return null;
        }
    }

    // Back-compat (single expr) if you need it elsewhere.
    Expr parse() {
        try {
            Expr expr = expression();
            consume(EOF, "Expect end of input after expression.");
            return expr;
        } catch (ParseError e) {
            return null;
        }
    }

    // statement → IDENT "<-" expression ";"
    private Expr statement() {
        Token name = consume(IDENTIFIER, "Expect island or 'rain' name.");
        consume(LEFT_ARROW, "Expect '<-' after name.");

        // Special case: <River>_area <- NUMBER ;
        if (name.lexeme.endsWith("_area")) {
            Token num = consume(NUMBER, "Area must be a number, e.g. Loguetown_area <- 12.5;");
            consume(SEMICOLON, "Expect ';' after area assignment.");
            return new Expr.Assign(name, new Expr.Literal((Double) num.literal));
        }

        Expr value = expression();
        consume(SEMICOLON, "Expect ';' after statement.");
        return new Expr.Assign(name, value);
    }

    // expression → term ( "+" term )*
    private Expr expression() {
        Expr expr = term();
        while (match(PLUS)) {
            Token op = previous();
            Expr right = term();
            expr = new Expr.Binary(expr, op, right);
        }
        return expr;
    }

    // term → IDENT | array | "(" expression ")" | "()"
    private Expr term() {
        if (match(IDENTIFIER)) {
            return new Expr.Variable(previous());
        }
        if (match(LEFT_SQUARE)) {
            // array → "[" number ( "," number )* "]"
            ArrayList<Double> vals = new ArrayList<>();
            if (!check(RIGHT_SQUARE)) {
                do {
                    Token num = consume(NUMBER, "Expect number in array.");
                    vals.add((Double) num.literal);
                } while (match(COMMA));
            }
            consume(RIGHT_SQUARE, "Expect ']' after array.");
            double[] arr = new double[vals.size()];
            for (int i = 0; i < vals.size(); i++)
                arr[i] = vals.get(i);
            return new Expr.Literal(arr);
        }
        if (match(LEFT_PAREN)) {
            if (match(RIGHT_PAREN)) {
                // "()": zero series literal (we resolve length from rainfall later; zero is
                // fine)
                return new Expr.Literal(new double[0]);
            }
            Expr e = expression();
            consume(RIGHT_PAREN, "Expect ')' after expression.");
            return new Expr.Grouping(e);
        }
        throw error(peek(), "Expect a name, array, or '()'.");
    }

    // helpers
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
        return !isAtEnd() && peek().type == type;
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