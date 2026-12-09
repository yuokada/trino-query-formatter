package io.github.yuokada.subcommand;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import io.github.yuokada.core.ExitCodes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HiveFormatTest {
    @TempDir
    Path directory;

    @Test
    void formatsHiveScriptAndChecksItsOutput() throws IOException {
        Path source = this.directory.resolve("query.hql");
        Path output = this.directory.resolve("formatted.hql");
        Files.writeString(source, "sElEcT /* preserve ; */ 'a;b' from example; select 2 -- tail");
        assertEquals(ExitCodes.WARNING, execute("--dir", this.directory.toString(), "--check"));
        assertEquals(ExitCodes.WARNING, execute(source.toString(), "--diff"));
        assertEquals(ExitCodes.OK, execute(source.toString(), "--output", output.toString()));
        String formatted = Files.readString(output);
        assertTrue(formatted.contains("SELECT"), formatted);
        assertTrue(formatted.contains("/* preserve ; */"), formatted);
        assertTrue(formatted.contains("'a;b'"), formatted);
        assertTrue(formatted.contains("-- tail\n;"), formatted);
        assertEquals(ExitCodes.OK, execute(output.toString(), "--check"));
    }

    @Test
    void stdinPreservesKeywordCaseWhenRequested() throws IOException {
        Path output = this.directory.resolve("stdin.hql");
        InputStream original = System.in;
        try {
            System.setIn(new ByteArrayInputStream("sElEcT 1".getBytes(StandardCharsets.UTF_8)));
            assertEquals(ExitCodes.OK, execute("-", "--keyword-case", "keep", "--output", output.toString()));
        } finally {
            System.setIn(original);
        }
        assertEquals("sElEcT 1;", Files.readString(output).strip());
    }

    @Test
    void invalidSecondStatementDoesNotOverwriteOutput() throws IOException {
        Path source = this.directory.resolve("invalid.hql");
        Path output = this.directory.resolve("formatted.hql");
        Files.writeString(source, "select 1;\nselect from");
        Files.writeString(output, "existing output");
        assertEquals(ExitCodes.ERROR, execute(source.toString(), "--output", output.toString()));
        assertEquals("existing output", Files.readString(output));
    }

    @Test
    void formatsQueryWithCteAndJoin() throws IOException {
        Path source = this.directory.resolve("joined.hql");
        Path output = this.directory.resolve("formatted.hql");
        Files.writeString(source, """
            with c as (select `order` from source_table)
            select c.`order` from c inner join target_table on c.`order` = target_table.id
            """);
        assertEquals(
                ExitCodes.OK, execute(source.toString(), "--keyword-case", "lower", "--output", output.toString()));
        String formatted = Files.readString(output);
        assertTrue(formatted.contains("`order`"), formatted);
        assertTrue(formatted.contains("join"), formatted);
        assertEquals(ExitCodes.OK, execute(output.toString(), "--keyword-case", "lower", "--check"));
    }

    @Test
    void rejectsHiveInsertOutsideCalciteSubset() throws IOException {
        Path source = this.directory.resolve("insert.hql");
        Files.writeString(source, "insert overwrite table warehouse partition (ds='2026-12-10') select 1");
        assertEquals(ExitCodes.ERROR, execute(source.toString()));
    }

    private static int execute(String... arguments) {
        String[] options = new String[arguments.length + 2];
        options[0] = "--dialect";
        options[1] = "hive";
        System.arraycopy(arguments, 0, options, 2, arguments.length);
        return new CommandLine(new Format()).execute(options);
    }
}
