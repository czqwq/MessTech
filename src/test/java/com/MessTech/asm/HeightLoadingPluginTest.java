package com.MessTech.asm;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class HeightLoadingPluginTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void earlySwitchRequiresExplicitTrue() throws Exception {
        Path file = folder.getRoot()
            .toPath()
            .resolve("MessTech.cfg");
        assertFalse(HeightLoadingPlugin.enabled(file));
        Files.write(file, "general {\r\n    B:unrelated=true\r\n}\r\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(HeightLoadingPlugin.enabled(file));
        Files.write(file, "# B:ENABLE_EXTENDED_HEIGHT=true\r\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(HeightLoadingPlugin.enabled(file));
        Files.write(file, "general {\r\n    B:ENABLE_EXTENDED_HEIGHT=false\r\n}\r\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(HeightLoadingPlugin.enabled(file));
        Files.write(file, "general {\r\n    B:ENABLE_EXTENDED_HEIGHT=true\r\n}\r\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(HeightLoadingPlugin.enabled(file));
    }

    @Test
    public void firstStartPreparesPhosphorBeforeArchaicFixIsDiscovered() throws Exception {
        Path file = folder.getRoot()
            .toPath()
            .resolve("config/archaicfix.cfg");
        HeightLoadingPlugin.updatePhosphorFile(file);
        assertTrue(
            new String(Files.readAllBytes(file), StandardCharsets.UTF_8)
                .contains("general {\n    B:enablePhosphor=false"));
        assertFalse(Files.exists(file.resolveSibling("archaicfix.cfg.before-messtech-height")));
    }

    @Test
    public void phosphorOverridePreservesOtherOptionsAndFirstBackup() throws Exception {
        Path file = folder.getRoot()
            .toPath()
            .resolve("archaicfix.cfg");
        String input = "general {\r\n    B:unrelated=true\r\n    B:enablePhosphor=true\r\n}\r\n";
        Files.write(file, input.getBytes(StandardCharsets.UTF_8));
        HeightLoadingPlugin.updatePhosphorFile(file);
        HeightLoadingPlugin.updatePhosphorFile(file);
        assertArrayEquals(
            input.replace("Phosphor=true", "Phosphor=false")
                .getBytes(StandardCharsets.UTF_8),
            Files.readAllBytes(file));
        assertArrayEquals(
            input.getBytes(StandardCharsets.UTF_8),
            Files.readAllBytes(file.resolveSibling("archaicfix.cfg.before-messtech-height")));
    }
}
