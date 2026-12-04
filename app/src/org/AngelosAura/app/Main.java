package org.AngelosAura.app;

import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;

import java.net.URISyntaxException;
import java.nio.file.Path;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.runtime.DesktopWindow;
import org.AngelosAura.app.runtime.GameApplication;

public final class Main {
    public static void main(String[] args) {
        if (args.length != 0 && (args.length != 2 || !args[0].equals("--map"))) {
            throw new IllegalArgumentException("Usage: app [--map <id>]");
        }
        Path assetsRoot = resolveAssetsRoot().toAbsolutePath().normalize();
        var assets = GameAssets.load(assetsRoot, args.length == 0 ? null : args[1]);
        var tuning = new GameTuning(assets.tuning());
        var window = new DesktopWindow();
        window.open(
                new GameApplication(window, assets, tuning, assetsRoot), tuning.get(RENDER_FPS));
    }

    private static Path resolveAssetsRoot() {
        String configured = System.getProperty("dnd.assets");
        if (configured != null) {
            return Path.of(configured);
        }

        try {
            Path appJar =
                    Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return appJar.getParent().getParent().resolve("assets");
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Cannot resolve the installed assets folder", e);
        }
    }
}
