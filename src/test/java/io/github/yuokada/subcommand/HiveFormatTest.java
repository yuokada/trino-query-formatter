package io.github.yuokada.subcommand;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.SequenceInputStream;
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
    void formatsHiveInsertAndLateralView() throws IOException {
        Path source = this.directory.resolve("warehouse.hql");
        Path output = this.directory.resolve("formatted.hql");
        Files.writeString(source, """
            insert overwrite table warehouse partition (ds='2026-12-10')
            select /*+ MAPJOIN(s) */ s.`select`, item from source_table s
            lateral view explode(s.items) lv as item
            where item <> 'a;b'
            """);
        assertEquals(
                ExitCodes.OK, execute(source.toString(), "--keyword-case", "lower", "--output", output.toString()));
        String formatted = Files.readString(output);
        assertTrue(formatted.contains("/*+ MAPJOIN(s) */"), formatted);
        assertTrue(formatted.contains("s.`select`"), formatted);
        assertTrue(formatted.contains("\nlateral view explode"), formatted);
        assertEquals(ExitCodes.OK, execute(output.toString(), "--keyword-case", "lower", "--check"));
    }

    @Test
    void streamsCompleteStatementsBeforeReadingEof() {
        String first = "select 'a;\n雪😀' /* a;\nb */ from `t;name`;\n";
        String expected = "SELECT 'a;\n雪😀' /* a;\nb */\nFROM `t;name`;" + System.lineSeparator();
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        InputStream subsequentInput = new ByteArrayInputStream("select 2".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public synchronized int read(byte[] bytes, int offset, int length) {
                assertEquals(expected, stdout.toString(StandardCharsets.UTF_8));
                return super.read(bytes, offset, length);
            }
        };
        InputStream originalIn = System.in;
        PrintStream originalOut = System.out;
        try (PrintStream capture = new PrintStream(stdout, true, StandardCharsets.UTF_8)) {
            System.setIn(new SequenceInputStream(
                    new ByteArrayInputStream(first.getBytes(StandardCharsets.UTF_8)), subsequentInput));
            System.setOut(capture);
            assertEquals(ExitCodes.OK, execute("-"));
            assertEquals(expected + "SELECT 2;" + System.lineSeparator(), stdout.toString(StandardCharsets.UTF_8));
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
        }
    }

    @Test
    void keepsEarlierStdoutAndReportsScriptLocationWhenLaterStatementFails() {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        InputStream originalIn = System.in;
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        try (PrintStream captureOut = new PrintStream(stdout, true, StandardCharsets.UTF_8);
                PrintStream captureErr = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream("select 1;\nselect from;".getBytes(StandardCharsets.UTF_8)));
            System.setOut(captureOut);
            System.setErr(captureErr);
            assertEquals(ExitCodes.ERROR, execute("-"));
            assertEquals("SELECT 1;" + System.lineSeparator(), stdout.toString(StandardCharsets.UTF_8));
            assertTrue(stderr.toString(StandardCharsets.UTF_8).contains("<stdin>:2:8:"));
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
    }

    @Test
    void invalidStdinDoesNotOverwriteOutputFile() throws IOException {
        Path output = this.directory.resolve("formatted.hql");
        Files.writeString(output, "existing output");
        InputStream originalIn = System.in;
        try {
            System.setIn(new ByteArrayInputStream("select 1;\nselect from;".getBytes(StandardCharsets.UTF_8)));
            assertEquals(ExitCodes.ERROR, execute("-", "--output", output.toString()));
        } finally {
            System.setIn(originalIn);
        }
        assertEquals("existing output", Files.readString(output));
    }

    private static int execute(String... arguments) {
        String[] options = new String[arguments.length + 2];
        options[0] = "--dialect";
        options[1] = "hive";
        System.arraycopy(arguments, 0, options, 2, arguments.length);
        return new CommandLine(new Format()).execute(options);
    }
}
