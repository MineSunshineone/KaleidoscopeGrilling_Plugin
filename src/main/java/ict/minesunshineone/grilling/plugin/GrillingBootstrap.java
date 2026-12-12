package ict.minesunshineone.grilling.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;

public final class GrillingBootstrap implements PluginBootstrap {
    private static final String DATAPACK_RESOURCE = "grilling-datapack.zip";
    private static final String WORLDGEN_PREFIX = "data/kaleidoscope_grilling/worldgen/";

    @Override
    public void bootstrap(BootstrapContext context) {
        boolean discoveryAvailable = false;
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.plugin.compat.GrillingBootstrapCompat");
            Method register = compat.getMethod("registerPepperTypesBeforeDiscovery", BootstrapContext.class);
            register.invoke(null, context);
            discoveryAvailable = true;
        } catch (ReflectiveOperationException | LinkageError legacyPaper) {
            context.getLogger().info("DATAPACK_DISCOVERY pre-hook skipped on this Paper build; pepper codecs will register during plugin load.");
        }
        SourceDataBootstrap.register(context, DATAPACK_RESOURCE, "grilling");
        if (!discoveryAvailable) {
            Path target = context.getDataDirectory().resolve(".generated/" + DATAPACK_RESOURCE);
            try {
                stripWorldgenEntries(target);
            } catch (IOException error) {
                throw new IllegalStateException("Cannot adapt legacy datapack " + target, error);
            }
        }
    }

    private static void stripWorldgenEntries(Path zipPath) throws IOException {
        if (!Files.isRegularFile(zipPath)) {
            return;
        }
        byte[] original = Files.readAllBytes(zipPath);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(original.length);
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(original));
             ZipOutputStream out = new ZipOutputStream(buffer)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                if (name.startsWith(WORLDGEN_PREFIX)) {
                    continue;
                }
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(0L);
                out.putNextEntry(copy);
                out.write(in.readAllBytes());
                out.closeEntry();
            }
        }
        Files.write(zipPath, buffer.toByteArray());
    }
}
