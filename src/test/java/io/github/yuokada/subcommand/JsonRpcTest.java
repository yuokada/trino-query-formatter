package io.github.yuokada.subcommand;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.yuokada.EntryCommand;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonRpcTest {

    private final ByteArrayOutputStream outContent = new ByteArrayOutputStream();
    private final PrintStream originalOut = System.out;
    private final java.io.InputStream originalIn = System.in;

    @BeforeEach
    void setUpStreams() {
        System.setOut(new PrintStream(outContent));
    }

    @AfterEach
    void restoreStreams() {
        System.setOut(originalOut);
        System.setIn(originalIn);
    }

    @Test
    void formatsAndAnalyzesTrinoSql() throws IOException {
        String input = """
            {"jsonrpc":"2.0","id":1,"method":"format","params":{"sql":"select try_cast(v as bigint) from catalog1.s.t;"}}
            {"jsonrpc":"2.0","id":2,"method":"analyze","params":{"sql":"select try_cast(v as bigint) from catalog1.s.t;"}}
            """;
        System.setIn(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));

        assertEquals(0, EntryCommand.newCommandLine().execute("json-rpc"));
        var lines = outContent.toString(StandardCharsets.UTF_8).lines().toList();
        assertEquals(2, lines.size());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode format = mapper.readTree(lines.get(0));
        assertEquals(1, format.path("id").asInt());
        assertEquals(
                "SELECT TRY_CAST(v AS bigint)\nFROM\n  catalog1.s.t\n",
                format.at("/result/sql").asText());
        JsonNode analyze = mapper.readTree(lines.get(1));
        assertEquals(2, analyze.path("id").asInt());
        assertEquals("Query", analyze.at("/result/analysis/queryType").asText());
        assertEquals("catalog1.s.t", analyze.at("/result/analysis/tables/0").asText());
    }
}
