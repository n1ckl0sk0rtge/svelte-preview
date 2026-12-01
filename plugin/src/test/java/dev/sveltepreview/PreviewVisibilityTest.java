package dev.sveltepreview;

import org.junit.Test;

import static org.junit.Assert.*;

public class PreviewVisibilityTest {
    @Test
    public void hidesForOtherFilesAndReturnsToTheSameComponent() {
        // Begin with previews enabled for the current Svelte component.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(true, false);
        assertTrue(visibility.isVisible());

        // Native hide notifications must preserve the existing preview across unrelated tabs.
        visibility.updateContext(false, false);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isVisible());
        assertTrue(visibility.isEnabled());
        assertTrue(visibility.isRuntimeActive());

        // Returning to the original file must restore visibility even without a component change.
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(true, false);
        assertTrue(visibility.isVisible());
        assertTrue(visibility.isEnabled());
    }

    @Test
    public void anotherToolWindowCanCoverThePreviewWithoutStoppingIt() {
        // Showing another tool window can hide the preview with the component still selected.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(false, false);
        assertFalse(visibility.isVisible());
        assertTrue(visibility.isEnabled());
        assertTrue(visibility.isRuntimeActive());

        // An explicit hide of the preview after reopening it still ends the session.
        visibility.windowVisibilityChanged(true, false);
        assertTrue(visibility.isVisible());
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isRuntimeActive());
    }

    @Test
    public void manuallyHiddenPreviewStaysHiddenAcrossFileSelections() {
        // Closing a visible preview is an explicit choice to disable it.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isEnabled());
        assertFalse(visibility.isRuntimeActive());

        // Neither unrelated files nor another Svelte component should reopen it.
        for (boolean svelteVisible : new boolean[]{false, true}) {
            visibility.updateContext(svelteVisible, false);
            visibility.windowVisibilityChanged(false, true);
            assertFalse(visibility.isVisible());
            assertFalse(visibility.isEnabled());
        }
    }

    @Test
    public void disabledProjectDoesNotOpenPreviewsUntilExplicitlyShown() {
        // Opening a Svelte component must honor the saved disabled preference.
        var visibility = new PreviewVisibility(false);
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isVisible());
        assertFalse(visibility.isEnabled());

        // Opening the native tool window enables automatic previews again.
        visibility.windowVisibilityChanged(true, false);
        assertTrue(visibility.isVisible());
        assertTrue(visibility.isEnabled());
    }

    @Test
    public void shortcutCanDisableATemporarilyHiddenPreview() {
        // Hide automatically, then disable while no preview is visible.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.updateContext(false, false);
        visibility.setEnabled(false);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isRuntimeActive());

        // A subsequent component selection must honor that explicit shortcut action.
        visibility.updateContext(true, false);
        assertFalse(visibility.isVisible());
        assertFalse(visibility.isEnabled());
    }

    @Test
    public void enablingOnAnotherFileWaitsForASvelteComponent() {
        // Enable the project while an unrelated editor tab is selected.
        var visibility = new PreviewVisibility(false);
        visibility.updateContext(false, false);
        visibility.setEnabled(true);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isVisible());
        assertTrue(visibility.isEnabled());
        assertFalse(visibility.isRuntimeActive());

        // Only Svelte components reveal the panel.
        visibility.updateContext(true, false);
        assertTrue(visibility.isVisible());
        assertTrue(visibility.isRuntimeActive());
    }

    @Test
    public void closingAllEditorsTemporarilyHidesPreviews() {
        // Losing the selected editor should behave like selecting an unrelated file.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.updateContext(false, false);
        visibility.windowVisibilityChanged(false, true);
        assertFalse(visibility.isVisible());
        assertTrue(visibility.isEnabled());
        assertTrue(visibility.isRuntimeActive());

        // Reopening a Svelte file resumes the enabled project.
        visibility.updateContext(true, false);
        assertTrue(visibility.isVisible());
    }

    @Test
    public void restoredPreferenceSurvivesRepeatedHiddenWindowEvents() {
        // Project startup may restore an enabled preview with an unrelated file selected.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(false, false);
        visibility.windowVisibilityChanged(false, true);
        visibility.windowVisibilityChanged(false, true);
        assertTrue(visibility.isEnabled());

        // Later tool window events must not undo the saved choice after the automatic show.
        visibility.updateContext(true, false);
        visibility.windowVisibilityChanged(true, false);
        visibility.windowVisibilityChanged(true, false);
        assertTrue(visibility.isVisible());
        assertTrue(visibility.isEnabled());
    }

    @Test
    public void airKeepsTheCurrentPreviewOpenUntilFocusLeaves() {
        // Moving focus to Air preserves the preview, including when Air fills the editor area.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.updateContext(true, true);
        assertTrue(visibility.isVisible());
        visibility.updateContext(false, true);
        assertTrue(visibility.isVisible());
        assertTrue(visibility.isRuntimeActive());

        // Leaving Air with no visible Svelte tab restores automatic hiding.
        visibility.updateContext(false, false);
        assertFalse(visibility.isVisible());
        assertTrue(visibility.isRuntimeActive());
    }

    @Test
    public void airRevealsAnExistingPreviewAndHonorsAnExplicitHide() {
        // Entering Air can reveal a preview that was temporarily hidden on another tab.
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(true, false);
        visibility.updateContext(false, false);
        visibility.updateContext(false, true);
        assertTrue(visibility.isVisible());

        // A manual hide still disables the preview, even while using Air.
        visibility.windowVisibilityChanged(false, true);
        visibility.updateContext(false, true);
        assertFalse(visibility.isVisible());
        assertFalse(visibility.isEnabled());
        assertFalse(visibility.isRuntimeActive());
    }

    @Test
    public void airAloneDoesNotStartAnEmptyPreview() {
        var visibility = new PreviewVisibility(true);
        visibility.updateContext(false, true);
        assertFalse(visibility.isVisible());
        assertFalse(visibility.isRuntimeActive());
    }
}
