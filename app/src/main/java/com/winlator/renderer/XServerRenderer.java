package com.winlator.renderer;

import com.winlator.widget.FrameRating;
import com.winlator.widget.XServerRendererView;

/**
 * Shared surface used by the X server and call sites that don't care whether
 * the compositor is the Vulkan-backed {@link VulkanRenderer} or the legacy
 * OpenGL {@link GLRenderer} (only kept alive for the VirGL passthrough path).
 */
public interface XServerRenderer {
    boolean isFullscreen();
    void setCursorVisible(boolean visible);
    String getForceFullscreenWMClass();
    void setForceFullscreenWMClass(String wmClass);
    void setUnviewableWMClasses(String... classes);
    void setOnFrameRenderedListener(Runnable r);
    void setFrameRating(FrameRating fr);
    XServerRendererView getRendererView();

    /**
     * [Y91] Reports the exact active display viewport mapping used by the renderer:
     * outSrc (X11 coordinates) -> outDst (Android View/Surface pixel coordinates).
     * Returns true when a valid viewport is active.
     */
    default boolean getDisplayViewport(android.graphics.RectF outDst, android.graphics.RectF outSrc) {
        return false;
    }

    /** [Y91] Unified scaling mode: 0 = FIT, 1 = STRETCH, 2 = FILL. */
    default void setOutputScalingMode(int mode) {}

    default int getOutputScalingMode() {
        return 0;
    }
}
