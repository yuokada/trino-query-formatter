package io.github.yuokada.core.hive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonToken;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ListTokenSource;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

import io.github.yuokada.core.KeywordCaseTransformer.KeywordCase;
import io.github.yuokada.core.hive.grammar.HiveLexer;
import io.github.yuokada.core.hive.grammar.HiveParser;

/** Formats HiveQL using the Hive grammar and original lexical tokens. */
public final class HiveFormatter {
    private static final Set<String> CLAUSES = Set.of(
            "selectClause",
            "fromClause",
            "whereClause",
            "groupByClause",
            "havingClause",
            "orderByClause",
            "clusterByClause",
            "sortByClause",
            "distributeByClause",
            "limitClause",
            "insertClause",
            "joinToken",
            "lateralView",
            "withClause",
            "qualifyClause");

    private HiveFormatter() {}

    /** A HiveQL syntax error, including its input location. */
    public static final class FormatException extends RuntimeException {
        private FormatException(String message) {
            super(message);
        }
    }

    /** Formats all statements before the caller writes any output. */
    public static List<String> format(String sql, String source, KeywordCase keywordCase, int indentSize) {
        BaseErrorListener errors = new BaseErrorListener() {
            @Override
            public void syntaxError(
                    Recognizer<?, ?> recognizer,
                    Object symbol,
                    int line,
                    int column,
                    String message,
                    RecognitionException cause) {
                throw new FormatException(source + ":" + line + ":" + (column + 1) + ": " + message);
            }
        };
        HiveLexer lexer = new HiveLexer(CharStreams.fromString(sql));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);

        List<String> formatted = new ArrayList<>();
        List<Token> statement = new ArrayList<>();
        while (true) {
            Token token = lexer.nextToken();
            if (token.getType() == HiveLexer.SEMICOLON || token.getType() == Token.EOF) {
                String result = formatStatement(statement, errors, keywordCase, indentSize);
                if (!result.isEmpty()) {
                    formatted.add(result);
                }
                statement.clear();
            } else {
                statement.add(token);
            }
            if (token.getType() == Token.EOF) {
                return formatted;
            }
        }
    }

    private static String formatStatement(
            List<Token> statement, BaseErrorListener errors, KeywordCase keywordCase, int indentSize) {
        List<Token> tokens = new ArrayList<>();
        for (Token token : statement) {
            CommonToken copy = new CommonToken(token);
            if (copy.getType() == HiveLexer.QUERY_HINT) {
                copy.setChannel(Token.HIDDEN_CHANNEL);
            }
            tokens.add(copy);
        }

        CommonTokenStream input = new CommonTokenStream(new ListTokenSource(tokens));
        Layout layout = new Layout();
        boolean hasSql = input.LA(1) != Token.EOF;
        if (hasSql) {
            HiveParser parser = new HiveParser(input);
            parser.removeErrorListeners();
            parser.addErrorListener(errors);
            layout.visit(parser.statement(), false, 0);
        }
        return render(tokens, layout, hasSql, keywordCase, indentSize);
    }

    private static String render(
            List<Token> tokens, Layout layout, boolean hasSql, KeywordCase keywordCase, int indentSize) {
        StringBuilder output = new StringBuilder();
        Token previous = null;
        StringBuilder gap = new StringBuilder();
        for (Token token : tokens) {
            if (token.getType() == HiveLexer.WHITE_SPACE) {
                gap.append(token.getText());
                continue;
            }
            int index = token.getTokenIndex();
            if (previous != null) {
                Integer depth = layout.lineStarts.get(index);
                if (depth != null || previous.getType() == HiveLexer.LINE_COMMENT) {
                    output.append('\n').append(" ".repeat((depth == null ? 0 : depth) * indentSize));
                } else if (!gap.isEmpty() || previous.getType() == HiveLexer.COMMA) {
                    output.append(' ');
                }
            }
            String text = token.getText();
            output.append(layout.keywords.contains(index) ? applyCase(text, keywordCase) : text);
            gap.setLength(0);
            previous = token;
        }
        if (hasSql) {
            if (previous != null && previous.getType() == HiveLexer.LINE_COMMENT) {
                output.append('\n');
            }
            output.append(';');
        }
        return output.toString();
    }

    private static String applyCase(String text, KeywordCase keywordCase) {
        return switch (keywordCase) {
            case UPPER -> text.toUpperCase(Locale.ROOT);
            case LOWER -> text.toLowerCase(Locale.ROOT);
            case KEEP -> text;
        };
    }

    private static final class Layout {
        private final Map<Integer, Integer> lineStarts = new HashMap<>();
        private final Set<Integer> keywords = new HashSet<>();

        private void visit(ParseTree node, boolean identifier, int depth) {
            if (node instanceof TerminalNode terminal) {
                Token token = terminal.getSymbol();
                String name = HiveLexer.VOCABULARY.getSymbolicName(token.getType());
                if (!identifier && name != null && name.startsWith("KW_")) {
                    this.keywords.add(token.getTokenIndex());
                }
                return;
            }

            ParserRuleContext context = (ParserRuleContext) node;
            String rule = HiveParser.ruleNames[context.getRuleIndex()];
            boolean withinIdentifier = identifier || rule.equals("id_") || rule.endsWith("Identifier");
            int indent = depth + (rule.equals("subQuerySource") || rule.equals("cteStatement") ? 1 : 0);
            if (CLAUSES.contains(rule)) {
                this.lineStarts.putIfAbsent(context.getStart().getTokenIndex(), indent);
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                visit(node.getChild(i), withinIdentifier, indent);
            }
        }
    }
}
