package com.refinedmods.refinedstorage.query.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Test;

import com.refinedmods.refinedstorage.query.lexer.Lexer;
import com.refinedmods.refinedstorage.query.lexer.LexerException;
import com.refinedmods.refinedstorage.query.lexer.LexerTokenMappings;
import com.refinedmods.refinedstorage.query.lexer.Source;
import com.refinedmods.refinedstorage.query.parser.node.Node;

/** Exercises the upstream lexer and parser together, using the default Grid mappings. */
public class ParserTest {

    private static List<Node> parse(String text) {
        Lexer lexer = new Lexer(new Source("grid", text), LexerTokenMappings.DEFAULT_MAPPINGS);
        lexer.scan();
        Parser parser = new Parser(lexer.getTokens(), ParserOperatorMappings.DEFAULT_MAPPINGS);
        parser.parse();
        return parser.getNodes();
    }

    @Test
    public void preservesLogicalPrecedenceAndLongestMatchingOperators() {
        List<Node> result = parse("x && y || z && >=42");
        assertEquals(1, result.size());
        assertEquals(
            "((x && y) || (z && >=42))",
            result.get(0)
                .toString());
    }

    @Test
    public void matchesQuotedUnicodeAndUnaryGroupExpressions() {
        List<Node> result = parse("@gregtech \"精炼 铁\" !(x && #y) 1k");
        assertEquals(4, result.size());
        assertEquals(
            "@gregtech",
            result.get(0)
                .toString());
        assertEquals(
            "精炼 铁",
            result.get(1)
                .toString());
        assertEquals(
            "!((x && #y))",
            result.get(2)
                .toString());
        assertEquals(
            "1k",
            result.get(3)
                .toString());
    }

    @Test
    public void reportsOffendingTokenForUnfinishedExpressions() {
        assertEquals(
            "&&",
            assertThrows(ParserException.class, () -> parse("x &&")).getToken()
                .content());
        assertEquals(
            "!",
            assertThrows(ParserException.class, () -> parse("!")).getToken()
                .content());
        assertEquals(
            "y",
            assertThrows(ParserException.class, () -> parse("(x || y")).getToken()
                .content());
        assertThrows(LexerException.class, () -> parse("\"unfinished"));
    }
}
