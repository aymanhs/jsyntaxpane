package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ModulePathTest {
    @Test
    public void descriptorDefinesAnExplicitOpenModule() throws Exception {
        Path library = Path.of(DefaultSyntaxKit.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var descriptor = ModuleFinder.of(library).find("io.github.aymanhs.jsyntaxpane").orElseThrow().descriptor();
        assertFalse(descriptor.isAutomatic());
        assertTrue(descriptor.isOpen());
        assertTrue(descriptor.exports().stream().anyMatch(export -> export.source().equals("jsyntaxpane")));
    }

    @Test
    public void namedModuleWorksForAnEmbeddingApplicationWithoutFlatLaf() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path library = Path.of(DefaultSyntaxKit.class.getProtectionDomain().getCodeSource().getLocation().toURI());

        Path output = Files.createTempDirectory("jsyntaxpane-module-test-");
        try {
            Path log = output.resolve("output.txt");
            Path libraryJar = output.resolve("jsyntaxpane.jar");
            run(log, Path.of(System.getProperty("java.home"), "bin", "jar").toString(),
                    "--create", "--file", libraryJar.toString(), "-C", library.toString(), ".");
            run(log, Path.of(System.getProperty("java.home"), "bin", "javac").toString(),
                    "--module-path", libraryJar.toString(), "-d", output.toString(),
                    "src/test/modules/smoke/module-info.java",
                    "src/test/modules/smoke/smoke/ModuleSmoke.java");
            run(log, Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "--module-path", libraryJar + java.io.File.pathSeparator + output,
                    "-m", "jsyntaxpane.smoke/smoke.ModuleSmoke");
            Path flatLaf = Path.of(Class.forName("com.formdev.flatlaf.FlatLightLaf")
                    .getProtectionDomain().getCodeSource().getLocation().toURI());
            run(log, Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "--module-path", libraryJar + java.io.File.pathSeparator + output + java.io.File.pathSeparator + flatLaf,
                    "--add-modules", "com.formdev.flatlaf",
                    "-m", "jsyntaxpane.smoke/smoke.ModuleSmoke", "with-flatlaf");
        } finally {
            try (var paths = Files.walk(output)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void run(Path log, String... command) throws Exception {
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor();
            fail("Modular smoke test timed out: " + command[0]);
        }
        assertEquals(0, process.exitValue(), Files.readString(log));
    }
}
