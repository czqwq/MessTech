package com.MessTech.asm;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.launchwrapper.Launch;

import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixins;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import io.github.extendedheight.core.HodgepodgeOverrides;

/** Coremods choose their lighting mixins before Forge registers the normal configuration screen. */
@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.Name("MessTechHeight")
public final class HeightLoadingPlugin implements IFMLLoadingPlugin {

    private static final String ARCHAIC = "org.embeddedt.archaicfix.config.ArchaicConfig";
    private static final Pattern SWITCH = option("ENABLE_EXTENDED_HEIGHT");
    private static final Pattern PHOSPHOR = option("enablePhosphor");
    private static final Pattern GENERAL = Pattern.compile("(?im)^[ \\t]*\"?general\"?[ \\t]*\\{[ \\t]*(?=\\r?$)");
    private final boolean enabled;

    public HeightLoadingPlugin() {
        Path config = new File(Launch.minecraftHome == null ? new File(".") : Launch.minecraftHome, "config").toPath();
        try {
            enabled = enabled(config.resolve("MessTech.cfg"));
            if (enabled) {
                disablePhosphor(config.resolve("archaicfix.cfg"));
                HodgepodgeOverrides.apply();
            }
            LogManager.getLogger("MessTech")
                .info("Embedded Extended Height enabled = {}", enabled);
        } catch (IOException | ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot configure Extended Height before lighting initialization", e);
        }
    }

    private static Pattern option(String key) {
        return Pattern.compile("(?im)^([ \\t]*B:\"?" + key + "\"?[ \\t]*=[ \\t]*)(true|false)(?=[ \\t]*\\r?$)");
    }

    static boolean enabled(Path file) throws IOException {
        if (!Files.exists(file)) return false;
        Matcher setting = SWITCH.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        return setting.find() && Boolean.parseBoolean(setting.group(2));
    }

    private static void disablePhosphor(Path file) throws IOException, ReflectiveOperationException {
        boolean present = Launch.classLoader.getResource(ARCHAIC.replace('.', '/') + ".class") != null;
        // A coremod discovered later may have neither a classpath entry nor a config file yet.
        updatePhosphorFile(file);
        // ArchaicCore may already have read the old value. Its early mixin predicates read this exact field.
        if (present) Class.forName(ARCHAIC, true, Launch.classLoader)
            .getField("enablePhosphor")
            .setBoolean(null, false);
    }

    static void updatePhosphorFile(Path file) throws IOException {
        String before = Files.exists(file) ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : "";
        Matcher value = PHOSPHOR.matcher(before);
        String after;
        if (value.find()) {
            after = value.replaceAll("$1false");
        } else {
            String nl = before.contains("\r\n") ? "\r\n" : "\n";
            Matcher general = GENERAL.matcher(before);
            String line = nl + "    B:enablePhosphor=false";
            after = general.find() ? before.substring(0, general.end()) + line + before.substring(general.end())
                : before + nl + "general {" + line + nl + "}" + nl;
        }
        if (before.equals(after)) return;
        Files.createDirectories(file.getParent());
        Path backup = file.resolveSibling("archaicfix.cfg.before-messtech-height");
        if (Files.exists(file) && !Files.exists(backup)) Files.copy(file, backup);
        Path temp = Files.createTempFile(file.getParent(), "archaicfix-", ".tmp");
        try {
            Files.write(temp, after.getBytes(StandardCharsets.UTF_8));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override
    public void injectData(Map<String, Object> data) {
        if (enabled) Mixins.addConfiguration("mixins.extendedheight.json");
    }

    @Override
    public String getModContainerClass() {
        return enabled ? "io.github.extendedheight.ExtendedHeightMod" : null;
    }

    @Override
    public String[] getASMTransformerClass() {
        return new String[0];
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
