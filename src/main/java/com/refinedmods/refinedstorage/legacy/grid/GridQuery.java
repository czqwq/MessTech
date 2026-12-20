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
            Lexer lexer = new Lexer(new Source("Grid", query), LexerTokenMappings.DEFAULT_MAPPINGS);
            lexer.scan();
            Parser parser = new Parser(lexer.getTokens(), ParserOperatorMappings.DEFAULT_MAPPINGS);
            parser.parse();
            return all(parser.getNodes());
        } catch (LexerException ex) {
            // NEI provides names such as "gregtech:gt.blockmachines", which contain non-identifier characters.
            if (query.indexOf('"') < 0 && !containsOperator(query)) {
                return row -> row.names()
                    .contains(query);
            }
            throw new IllegalArgumentException(ex);
        } catch (ParserException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    static String normalize(String text) {
        return text.trim()
            .toLowerCase(Locale.ROOT);
    }

    private static boolean containsOperator(String query) {
        for (int i = 0; i < query.length(); i++) {
            if ("@#$!|&<>=()".indexOf(query.charAt(i)) >= 0) return true;
        }
        return false;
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
            String name = literal.token()
                .content();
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
                String value = literal.token()
                    .content();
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
