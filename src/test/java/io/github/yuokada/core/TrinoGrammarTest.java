package io.github.yuokada.core;

import java.io.IOException;
import java.util.Collections;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import io.trino.grammar.jsonpath.JsonPathParser;
import io.trino.grammar.sql.SqlBaseLexer;
import io.trino.grammar.sql.SqlBaseParser;
import io.trino.grammar.sql.SqlKeywords;
import io.trino.grammar.type.TypeCalculationParser;

import io.github.yuokada.api.FormatterApi;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks that only the application supplies the Trino grammar classes. */
class TrinoGrammarTest {

    @ParameterizedTest
    @ValueSource(
            classes = {
                SqlBaseLexer.class,
                SqlBaseParser.class,
                SqlKeywords.class,
                JsonPathParser.class,
                TypeCalculationParser.class
            })
    void loadsGrammarFromApplicationWithoutDuplicateDefinitions(Class<?> grammarClass) throws IOException {
        assertEquals(
                FormatterApi.class.getProtectionDomain().getCodeSource().getLocation(),
                grammarClass.getProtectionDomain().getCodeSource().getLocation());
        String resource = grammarClass.getName().replace('.', '/') + ".class";
        assertEquals(
                1,
                Collections.list(grammarClass.getClassLoader().getResources(resource))
                        .size(),
                resource);
    }
}
