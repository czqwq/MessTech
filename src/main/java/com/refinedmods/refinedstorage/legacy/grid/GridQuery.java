package com.refinedmods.refinedstorage.legacy.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import com.refinedmods.refinedstorage.query.lexer.Lexer;
import com.refinedmods.refinedstorage.query.lexer.LexerException;
import com.refinedmods.refinedstorage.query.lexer.LexerTokenMappings;
import com.refinedmods.refinedstorage.query.lexer.Source;
import com.refinedmods.refinedstorage.query.lexer.TokenType;
import com.refinedmods.refinedstorage.query.parser.Parser;
import com.refinedmods.refinedstorage.query.parser.ParserException;
import com.refinedmods.refinedstorage.query.parser.ParserOperatorMappings;
import com.refinedmods.refinedstorage.query.parser.node.BinOpNode;
import com.refinedmods.refinedstorage.query.parser.node.LiteralNode;
import com.refinedmods.refinedstorage.query.parser.node.Node;
import com.refinedmods.refinedstorage.query.parser.node.ParenNode;
import com.refinedmods.refinedstorage.query.parser.node.UnaryOpNode;

/** GridQueryParser adapted to Forge ore dictionary names and local, lazily generated tooltips. */
final class GridQuery {

    interface Row {

        String names();

        String mods();

        String ores();

        String tooltip();

        long amount();
    }

    private GridQuery() {}

    static Predicate<Row> parse(String text) {
        String query = normalize(text);
        if (query.isEmpty()) return row -> true;
        try {
            Lexer lexer = new Lexer(new Source("Grid", registryLiterals(query)), LexerTokenMappings.DEFAULT_MAPPINGS);
            lexer.scan();
            Parser parser = new Parser(lexer.getTokens(), ParserOperatorMappings.DEFAULT_MAPPINGS);
            parser.parse();
            return all(parser.getNodes());
        } catch (LexerException | ParserException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    static String normalize(String text) {
        return text.trim()
            .toLowerCase(Locale.ROOT);
    }

    // NEI supplies registry names like gregtech:gt.metaitem.01 and hyphenated mod ids. Quote just the
    // affected token so an adjacent predicate, quantity comparison or boolean expression still parses.
    private static String registryLiterals(String query) {
        StringBuilder out = new StringBuilder(query.length());
        int i = 0;
        while (i < query.length()) {
            char current = query.charAt(i);
            if (current == '"') {
                int end = query.indexOf('"', i + 1);
                if (end < 0) throw new IllegalArgumentException("Unterminated search string");
                out.append(query, i, end + 1);
                i = end + 1;
            } else if (Character.isWhitespace(current)) {
                out.append(' ');
                i++;
            } else if (operator(current)) {
                out.append(current);
                i++;
            } else {
                int from = i;
                boolean quote = false;
                while (i < query.length()) {
                    char c = query.charAt(i);
                    if (c == '"' || Character.isWhitespace(c) || operator(c)) break;
                    if (c != '/' && c != '_' && !Character.isLetterOrDigit(c)) quote = true;
                    ++i;
                }
                if (quote) out.append('"');
                out.append(query, from, i);
                if (quote) out.append('"');
            }
        }
        return out.toString();
    }

    private static boolean operator(char c) {
        return "@#$!|&<>=()".indexOf(c) >= 0;
    }

    private static Predicate<Row> all(List<Node> nodes) {
        List<Predicate<Row>> filters = new ArrayList<>();
        for (Node node : nodes) filters.add(compile(node));
        return row -> {
            for (Predicate<Row> filter : filters) {
                if (!filter.test(row)) return false;
            }
            return true;
        };
    }

    private static Predicate<Row> compile(Node node) {
        if (node instanceof LiteralNode literal) {
            String name = normalize(
                literal.token()
                    .content());
            return row -> row.names()
                .contains(name);
        }
        if (node instanceof ParenNode group) return all(group.nodes());
        if (node instanceof BinOpNode binary) {
            Predicate<Row> left = compile(binary.left());
            Predicate<Row> right = compile(binary.right());
            return "&&".equals(
                binary.binOp()
                    .content()) ? left.and(right) : left.or(right);
        }
        if (node instanceof UnaryOpNode unary) {
            String operator = unary.operator()
                .content();
            if ("!".equals(operator)) return compile(unary.node()).negate();
            if (unary.node() instanceof LiteralNode literal) {
                String value = normalize(
                    literal.token()
                        .content());
                return switch (operator) {
                    case "@" -> row -> row.mods()
                        .contains(value);
                    case "#" -> row -> row.ores()
                        .contains(value);
                    case "$" -> row -> row.tooltip()
                        .contains(value);
                    default -> compare(operator, literal);
                };
            }
        }
        throw new IllegalArgumentException("Expected grid expression");
    }

    private static Predicate<Row> compare(String operator, LiteralNode literal) {
        if (literal.token()
            .type() != TokenType.INTEGER_NUMBER) throw new IllegalArgumentException("Expected integer");
        long count = Long.parseLong(
            literal.token()
                .content());
        return switch (operator) {
            case ">" -> row -> row.amount() > count;
            case ">=" -> row -> row.amount() >= count;
            case "<" -> row -> row.amount() < count;
            case "<=" -> row -> row.amount() <= count;
            case "=" -> row -> row.amount() == count;
            default -> throw new IllegalArgumentException("Unknown grid operator");
        };
    }
}
