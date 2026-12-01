package dev.sveltepreview;

final class PreviewVisibility {
    private boolean enabled;
    private boolean visible;
    private boolean svelteVisible;
    private boolean airFocused;
    private boolean runtimeActive;

    PreviewVisibility(boolean enabled) {
        this.enabled = enabled;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isVisible() {
        return visible;
    }

    boolean isRuntimeActive() {
        return runtimeActive;
    }

    void updateContext(boolean svelteVisible, boolean airFocused) {
        // A visible Svelte editor can start a preview. Air can keep that preview open.
        this.svelteVisible = svelteVisible;
        this.airFocused = airFocused;
        followContext();
    }

    void setEnabled(boolean value) {
        enabled = value;
        followContext();
    }

    private void followContext() {
        // Keep an existing preview available to MCP while focus moves away from the component.
        runtimeActive = enabled && (runtimeActive || svelteVisible);

        // Air can show the last preview even when its component is behind another tab.
        visible = enabled && (svelteVisible || (airFocused && runtimeActive));
    }

    void windowVisibilityChanged(boolean value, boolean hideAction) {
        // Our own visibility changes already match the native notification.
        if (visible == value) return;

        // Another tool window can cover this one without closing its preview.
        if (value || hideAction) setEnabled(value);
        else visible = false;
    }
}
