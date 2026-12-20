package com.refinedmods.refinedstorage.query.parser;

import java.util.HashMap;
import java.util.Map;

import com.refinedmods.refinedstorage.query.lexer.Token;

public class ParserOperatorMappings {

    public static final ParserOperatorMappings DEFAULT_MAPPINGS = new ParserOperatorMappings()
        .addBinaryOperator("||", new Operator(0, Associativity.LEFT))
        .addBinaryOperator("&&", new Operator(1, Associativity.LEFT));

    private final Map<String, Operator> binaryOperatorPrecedenceMap = new HashMap<>();

    public ParserOperatorMappings addBinaryOperator(final String content, final Operator operator) {
        binaryOperatorPrecedenceMap.put(content, operator);
        return this;
    }

    public Operator getOperator(final Token token) {
        return binaryOperatorPrecedenceMap.get(token.content());
    }
}
