package org.AngelosAura.app.runtime;

import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics.DisplayMode;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import org.AngelosAura.app.GameTuning;
import org.lwjgl.glfw.GLFW;

/** Starts the LWJGL desktop window and manages fullscreen transitions. */
public final class DesktopWindow {
    private int windowedWidth;
    private int windowedHeight;

    /** Opens fullscreen on the primary display with the configured frame cap and vertical sync. */
    public void open(ApplicationListener listener, GameTuning tuning) {
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("DND - Alpha");
        config.setFullscreenMode(Lwjgl3ApplicationConfiguration.getDisplayMode());
        config.setForegroundFPS(tuning.get(RENDER_FPS));
        config.useVsync(tuning.get(RENDER_VSYNC) != 0);
        new Lwjgl3Application(listener, config);
    }

    /** Installs the F11 handler and calculates the initial windowed size. */
    public void installFullscreenShortcut() {
        windowedWidth = Math.clamp(Gdx.graphics.getWidth() * 4 / 5, 1, 960);
        windowedHeight = Math.clamp(Gdx.graphics.getHeight() * 4 / 5, 1, 720);
        Gdx.input.setInputProcessor(
                new InputAdapter() {
                    /**
                     * Queues a fullscreen toggle on the application thread and consumes the
                     * shortcut.
                     */
                    @Override
                    public boolean keyDown(int keycode) {
                        if (keycode != Input.Keys.F11) {
                            return false;
                        }
                        Gdx.app.postRunnable(DesktopWindow.this::toggleFullscreen);
                        return true;
                    }
                });
    }

    /** Switches display modes and remembers the windowed size for a later restore. */
    private void toggleFullscreen() {
        if (Gdx.graphics.isFullscreen()) {
            if (usesWayland()) {
                setWaylandWindowedMode();
            } else {
                Gdx.graphics.setWindowedMode(windowedWidth, windowedHeight);
            }
        } else {
            windowedWidth = Gdx.graphics.getWidth();
            windowedHeight = Gdx.graphics.getHeight();
            // Use the same primary display as startup without looking up the window's
            // position.
            var displayMode = Lwjgl3ApplicationConfiguration.getDisplayMode();
            if (usesWayland()) {
                setWaylandFullscreenMode(displayMode);
            } else {
                Gdx.graphics.setFullscreenMode(displayMode);
            }
        }
    }

    // wayland-specific functions, bon uses wayland for devel so syempre may favoritism <3
    /** Detects whether GLFW is running on the Wayland platform. */
    private boolean usesWayland() {
        return GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_WAYLAND;
    }

    /** Restores a window on Wayland through GLFW so the compositor can place it. */
    private void setWaylandWindowedMode() {
        // Wayland leaves placement of the resized window to the compositor.
        GLFW.glfwSetWindowMonitor(
                windowHandle(), 0, 0, 0, windowedWidth, windowedHeight, GLFW.GLFW_DONT_CARE);
    }

    /** Attaches the window to the primary monitor with the requested fullscreen mode. */
    private void setWaylandFullscreenMode(DisplayMode displayMode) {
        GLFW.glfwSetWindowMonitor(
                windowHandle(),
                GLFW.glfwGetPrimaryMonitor(),
                0,
                0,
                displayMode.width,
                displayMode.height,
                displayMode.refreshRate);
    }

    /** Returns the native GLFW window handle needed for the Wayland mode switch. */
    private long windowHandle() {
        return ((Lwjgl3Graphics) Gdx.graphics).getWindow().getWindowHandle();
    }
}
