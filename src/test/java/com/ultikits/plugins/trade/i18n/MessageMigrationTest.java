package com.ultikits.plugins.trade.i18n;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MessageMigrationTest {

    @Test
    public void bothCataloguesUseTheFrameworkMessagesDirectory() throws Exception {
        Path resources = Path.of("src/main/resources");
        for (String locale : List.of("en", "zh")) {
            Path catalogue = resources.resolve("messages/" + locale + ".yml");
            assertTrue(Files.isRegularFile(catalogue), catalogue.toString());
            assertTrue(Files.readString(catalogue).contains("trade.command.description:"));
            assertFalse(Files.exists(resources.resolve("lang/" + locale + ".yml")));
        }
    }

    @Test
    void moduleNeverCallsTheRemovedTranslationMethod() throws Exception {
        Pattern removedCall = Pattern.compile("\\bi18n\\s*\\(");
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path source : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                assertFalse(removedCall.matcher(Files.readString(source)).find(), source.toString());
            }
        }
    }
}
