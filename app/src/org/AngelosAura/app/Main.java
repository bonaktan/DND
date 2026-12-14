package org.AngelosAura.app;

import java.net.URISyntaxException;
import java.nio.file.Path;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.runtime.DesktopWindow;
import org.AngelosAura.app.runtime.GameApplication;

/** Resolves the installed game assets and launches the desktop game. */
public final class Main {
    /** Loads the configured startup map and settings, then opens the desktop window. */
    public static void main(String[] args) {
        if (args.length != 0) {
            throw new IllegalArgumentException("Usage: app");
        }
        Path assetsRoot = resolveAssetsRoot().toAbsolutePath().normalize();
        var assets = GameAssets.load(assetsRoot);
        var tuning = new GameTuning(assets.tuning());
        var window = new DesktopWindow();
        window.open(new GameApplication(window, assets, tuning, assetsRoot), tuning);
    }

    /** Chooses the configured asset root or locates the assets beside the installed application. */
    private static Path resolveAssetsRoot() {
        String configured = System.getProperty("dnd.assets");
        if (configured != null) {
            return Path.of(configured);
        }

        try {
            Path appJar = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return appJar.getParent().getParent().resolve("assets");
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Cannot resolve the installed assets folder", e);
        }
    }
}
