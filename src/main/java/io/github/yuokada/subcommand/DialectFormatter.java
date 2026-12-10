package io.github.yuokada.subcommand;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.yuokada.api.FormatterApi;
import io.github.yuokada.core.KeywordCaseTransformer.KeywordCase;
import io.github.yuokada.core.hive.HiveFormatter;
import io.github.yuokada.subcommand.util.SqlInput;
import io.github.yuokada.subcommand.util.SqlInput.IoConsumer;

/** Formats CLI input according to the selected SQL dialect. */
@FunctionalInterface
interface DialectFormatter {

    /**
     * Prepares a file or stdin for output. Dialects that validate the whole script do so here,
     * before the caller opens its output file. Streaming dialects can defer reads until traversal.
     */
    FormattedInput prepare(String sourceName, boolean stdin) throws IOException;

    /** A sequence of formatted statements, including their output terminators. */
    @FunctionalInterface
    interface FormattedInput {
        void forEach(IoConsumer<String> output) throws IOException;
    }

    static DialectFormatter trino(KeywordCase keywordCase, int indentSize) {
        return (sourceName, stdin) -> output -> {
            IoConsumer<String> emit =
                    statement -> output.accept(FormatterApi.formatStatement(statement, keywordCase, indentSize) + ";");
            if (stdin) {
                SqlInput.forEachStatementFromStdin((index, statement) -> emit.accept(statement));
            } else {
                SqlInput.forEachStatementFromFile(sourceName, emit);
            }
        };
    }

    static DialectFormatter hive(KeywordCase keywordCase, int indentSize, boolean streamStdin) {
        return (sourceName, stdin) -> {
            if (stdin && streamStdin) {
                return output -> HiveFormatter.formatStreaming(
                        new InputStreamReader(System.in, StandardCharsets.UTF_8),
                        sourceName,
                        keywordCase,
                        indentSize,
                        statement -> {
                            try {
                                output.accept(statement);
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        });
            }
            String sql = stdin
                    ? new String(System.in.readAllBytes(), StandardCharsets.UTF_8)
                    : SqlInput.readFileUtf8(sourceName);
            List<String> statements = HiveFormatter.format(sql, sourceName, keywordCase, indentSize);
            return output -> {
                for (String statement : statements) {
                    output.accept(statement);
                }
            };
        };
    }
}
