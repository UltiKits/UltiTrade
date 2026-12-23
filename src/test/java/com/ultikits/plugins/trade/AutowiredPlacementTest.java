package com.ultikits.plugins.trade;

import com.ultikits.ultitools.annotations.Autowired;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.AnnotatedElement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("@Autowired is only on fields: the framework ignores it elsewhere and warns at every start")
class AutowiredPlacementTest {

    @Test
    void noConstructorOrMethodCarriesIt() throws Exception {
        Path root = Path.of(UltiTrade.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> classes;
        try (var files = Files.walk(root)) {
            classes = files.filter(file -> file.toString().endsWith(".class")).toList();
        }
        List<String> misplaced = new ArrayList<>();
        int fields = 0;
        for (Path file : classes) {
            String name = root.relativize(file).toString().replace(java.io.File.separatorChar, '.');
            Class<?> type = Class.forName(name.substring(0, name.length() - ".class".length()), false, getClass().getClassLoader());
            fields += (int) Arrays.stream(type.getDeclaredFields()).filter(AutowiredPlacementTest::autowired).count();
            Arrays.stream(type.getDeclaredConstructors()).filter(AutowiredPlacementTest::autowired)
                    .forEach(constructor -> misplaced.add(constructor.toString()));
            Arrays.stream(type.getDeclaredMethods()).filter(AutowiredPlacementTest::autowired)
                    .forEach(method -> misplaced.add(method.toString()));
        }
        assertThat(fields).as("control: the scan sees the module's injected fields").isPositive();
        assertThat(misplaced).isEmpty();
    }

    private static boolean autowired(AnnotatedElement element) {
        return element.isAnnotationPresent(Autowired.class);
    }
}
