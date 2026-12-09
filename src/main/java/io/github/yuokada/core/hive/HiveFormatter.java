package io.github.yuokada.core.hive;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.dialect.HiveSqlDialect;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.pretty.SqlPrettyWriter;
import org.apache.calcite.util.Litmus;

import io.github.yuokada.core.KeywordCaseTransformer.KeywordCase;

/** Formats the HiveQL query subset accepted by Calcite. */
public final class HiveFormatter {
    private static final SqlParser.Config PARSER = SqlParser.config().withLex(Lex.MYSQL);

    // Keep source tokens and offsets so Calcite cannot rewrite literals, identifiers or operators.
    private static final Pattern TOKEN = Pattern.compile("\\s+|--[^\\r\\n]*|/\\*[\\s\\S]*?\\*/"
            + "|'(?:''|\\\\[\\s\\S]|[^'\\\\])*+'"
            + "|\"(?:\"\"|\\\\[\\s\\S]|[^\"\\\\])*+\""
            + "|`(?:``|[^`])*+`"
            + "|[\\p{L}\\p{N}_$]+|<>|!=|<=|>=|\\|\\||.");

    private HiveFormatter() {}

    /** A HiveQL formatting error, including its input location. */
    public static final class FormatException extends RuntimeException {
        private FormatException(String message) {
            super(message);
        }
    }

    /** Formats all statements before the caller writes any output. */
    public static List<String> format(String sql, String source, KeywordCase keywordCase, int indentSize) {
        List<String> output = new ArrayList<>();
        int start = 0;
        for (Lexeme token : tokenize(sql)) {
            if (token.text().equals(";")) {
                addStatement(output, sql, start, token.start(), source, keywordCase, indentSize);
                start = token.end();
            }
        }
        addStatement(output, sql, start, sql.length(), source, keywordCase, indentSize);
        return output;
    }

    private static void addStatement(
            List<String> output,
            String sql,
            int start,
            int end,
            String source,
            KeywordCase keywordCase,
            int indentSize) {
        String original = sql.substring(start, end);
        if (original.isBlank()) {
            return;
        }
        List<Lexeme> tokens = tokenize(original);
        List<Lexeme> code = codeTokens(tokens);
        if (code.isEmpty()) {
            output.add(original.strip());
            return;
        }
        SqlNode query;
        try {
            query = SqlParser.create(original, PARSER).parseQuery();
        } catch (SqlParseException e) {
            SqlParserPos position = e.getPos();
            int offset = offsetAt(original, position.getLineNum(), position.getColumnNum());
            throw failure(sql, source, start + offset, "unsupported or invalid HiveQL query");
        }
        String upper = pretty(query, indentSize, false);
        String lower = pretty(query, indentSize, true);
        List<Lexeme> upperTokens = codeTokens(tokenize(upper));
        List<Lexeme> lowerTokens = codeTokens(tokenize(lower));
        if (!canPreserve(code, upperTokens, lowerTokens)) {
            throw failure(
                    sql,
                    source,
                    start + code.get(0).start(),
                    "Calcite cannot format this HiveQL query without changing its tokens");
        }
        String rendered = render(tokens, upperTokens, lowerTokens, upper, keywordCase);
        verifyQuery(query, rendered, sql, source, start + code.get(0).start());
        output.add(rendered);
    }

    private static void verifyQuery(SqlNode original, String rendered, String script, String source, int offset) {
        try {
            String statement = rendered.substring(0, rendered.length() - 1);
            if (original.equalsDeep(SqlParser.create(statement, PARSER).parseQuery(), Litmus.IGNORE)) {
                return;
            }
        } catch (SqlParseException e) {
            throw failure(script, source, offset, "formatted HiveQL query could not be parsed");
        }
        throw failure(script, source, offset, "formatted HiveQL query changed its structure");
    }

    private static String pretty(SqlNode query, int indentSize, boolean lower) {
        return new SqlPrettyWriter(SqlPrettyWriter.config()
                        .withDialect(HiveSqlDialect.DEFAULT)
                        .withIndentation(indentSize)
                        .withQuoteAllIdentifiers(false)
                        .withKeywordsLowerCase(lower))
                .format(query);
    }

    private static boolean canPreserve(List<Lexeme> original, List<Lexeme> upper, List<Lexeme> lower) {
        if (original.size() != upper.size() || original.size() != lower.size()) {
            return false;
        }
        for (int i = 0; i < original.size(); i++) {
            String source = original.get(i).text();
            String high = upper.get(i).text();
            String low = lower.get(i).text();
            if (!high.equalsIgnoreCase(low)
                    || (!source.equals(high) && (high.equals(low) || !source.equalsIgnoreCase(high)))) {
                return false;
            }
        }
        return true;
    }

    private static String render(
            List<Lexeme> source, List<Lexeme> upper, List<Lexeme> lower, String layout, KeywordCase keywordCase) {
        StringBuilder result = new StringBuilder();
        int offset = 0;
        int index = 0;
        boolean afterComment = false;
        boolean lineComment = false;
        for (Lexeme token : source) {
            if (token.comment()) {
                if (!result.isEmpty()) {
                    result.append(lineComment ? '\n' : ' ');
                }
                result.append(token.text());
                afterComment = true;
                lineComment = token.text().startsWith("--");
                continue;
            }
            Lexeme high = upper.get(index);
            String gap = layout.substring(offset, high.start());
            if (lineComment && !gap.contains("\n")) {
                result.append('\n');
            } else if (afterComment && gap.isEmpty()) {
                result.append(' ');
            }
            result.append(gap);
            result.append(
                    switch (keywordCase) {
                        case UPPER -> high.text();
                        case LOWER -> lower.get(index).text();
                        case KEEP -> token.text();
                    });
            offset = high.end();
            index++;
            afterComment = false;
            lineComment = false;
        }
        if (lineComment) {
            result.append('\n');
        }
        return result.append(';').toString();
    }

    private static List<Lexeme> tokenize(String sql) {
        List<Lexeme> tokens = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(sql);
        while (matcher.find()) {
            String text = matcher.group();
            if (!text.isBlank()) {
                tokens.add(new Lexeme(text, matcher.start(), matcher.end()));
            }
        }
        return tokens;
    }

    private static List<Lexeme> codeTokens(List<Lexeme> tokens) {
        return tokens.stream().filter(token -> !token.comment()).toList();
    }

    private static int offsetAt(String sql, int line, int column) {
        int offset = 0;
        for (int i = 1; i < line; i++) {
            int newline = sql.indexOf('\n', offset);
            if (newline < 0) {
                return sql.length();
            }
            offset = newline + 1;
        }
        return Math.min(sql.length(), offset + Math.max(0, column - 1));
    }

    private static FormatException failure(String sql, String source, int offset, String message) {
        int line = 1;
        int column = 1;
        for (int i = 0; i < offset; i++) {
            if (sql.charAt(i) == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
        return new FormatException(source + ":" + line + ":" + column + ": " + message);
    }

    private record Lexeme(String text, int start, int end) {
        private boolean comment() {
            return this.text.startsWith("--") || this.text.startsWith("/*");
        }
    }
}
