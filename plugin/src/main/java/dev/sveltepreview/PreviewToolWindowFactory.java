package dev.sveltepreview;

import com.intellij.ide.DataManager;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

import javax.swing.SwingUtilities;
import java.awt.KeyboardFocusManager;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class PreviewToolWindowFactory implements ToolWindowFactory {
    private static final Key<VisibilityController> VISIBILITY = Key.create("svelte-preview.visibility");
    private static final DataKey<Object> AIR_SESSION = DataKey.create("air.session.view.tab.context");

    @Override
    public void init(@NotNull ToolWindow toolWindow) {
        // Watch editor tabs before lazy content creation so restored previews can reopen on Svelte files.
        var project = toolWindow.getProject();
        var controller = new VisibilityController(project, toolWindow);
        project.putUserData(VISIBILITY, controller);
        var connection = project.getMessageBus().connect(toolWindow.getDisposable());
        connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override
            public void selectionChanged(@NotNull FileEditorManagerEvent event) {
                controller.scheduleRefresh(true);
            }

            @Override
            public void fileOpened(@NotNull FileEditorManager manager, @NotNull VirtualFile file) {
                controller.scheduleRefresh(true);
            }

            @Override
            public void fileClosed(@NotNull FileEditorManager manager, @NotNull VirtualFile file) {
                controller.scheduleRefresh(true);
            }
        });
        connection.subscribe(ToolWindowManagerListener.TOPIC, new ToolWindowManagerListener() {
            @Override
            public void stateChanged(@NotNull ToolWindowManager manager, @NotNull ToolWindow changedWindow,
                                     @NotNull ToolWindowManagerEventType change) {
                controller.windowVisibilityChanged(changedWindow == toolWindow && change == ToolWindowManagerEventType.HideToolWindow);
            }

            @Override
            public void stateChanged(@NotNull ToolWindowManager manager, @NotNull ToolWindowManagerEventType change) {
                controller.windowVisibilityChanged(false);
            }
        });

        // Air chats can gain focus in a tool window without changing the open editor tabs.
        var focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        PropertyChangeListener focusListener = event -> controller.scheduleRefresh(false);
        focusManager.addPropertyChangeListener("permanentFocusOwner", focusListener);
        Disposer.register(toolWindow.getDisposable(),
            () -> focusManager.removePropertyChangeListener("permanentFocusOwner", focusListener));

        // Wait for the platform to finish restoring its tool window layout.
        ApplicationManager.getApplication().invokeLater(controller::restore);
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        // Tie the browser and child process to the tool window content's lifetime.
        var panel = new PreviewPanel(project);
        var content = ContentFactory.getInstance().createContent(panel, "", false);
        content.setDisposer(panel);
        toolWindow.getContentManager().addContent(content);

        // Put the preview gear on the right of the native title bar beside the window controls.
        toolWindow.setTitleActions(List.of(panel.previewActions()));

        // Let the controller select the initial component and start its preview once the panel is ready.
        var controller = project.getUserData(VISIBILITY);
        controller.panel = panel;
        controller.scheduleRefresh(true);
    }

    static boolean isPreviewEnabled(Project project) {
        var controller = project.getUserData(VISIBILITY);
        return controller != null && controller.state != null && controller.state.isEnabled();
    }

    static PreviewPanel existingPanel(Project project) {
        var controller = project.getUserData(VISIBILITY);
        return controller == null ? null : controller.panel;
    }

    static void setPreviewEnabled(Project project, boolean enabled) {
        // The shortcut must also disable previews while they are temporarily hidden.
        var controller = project.getUserData(VISIBILITY);
        if (controller == null) return;
        controller.restore();
        if (controller.state == null) return;
        controller.state.setEnabled(enabled);
        controller.apply();
    }

    private static final class VisibilityController {
        private final Project project;
        private final ToolWindow window;
        private PreviewVisibility state;
        private PreviewPanel panel;
        private VirtualFile component;
        private boolean airFocused;
        private boolean refreshScheduled;
        private boolean editorChanged;

        private VisibilityController(Project project, ToolWindow window) {
            this.project = project;
            this.window = window;
        }

        private void restore() {
            // Restore the explicit preference independently of the platform's saved visibility.
            if (unavailable() || state != null) return;
            state = new PreviewVisibility(PropertiesComponent.getInstance(project)
                .getBoolean("svelte-preview.enabled", window.isVisible()));
            refreshContext(true);
        }

        private void scheduleRefresh(boolean selectionChanged) {
            // Read the editor and focus together after IntelliJ finishes switching tabs.
            editorChanged |= selectionChanged;
            if (refreshScheduled) return;
            refreshScheduled = true;
            ApplicationManager.getApplication().invokeLater(() -> {
                boolean selectionUpdated = editorChanged;
                editorChanged = false;
                refreshScheduled = false;
                refreshContext(selectionUpdated);
            });
        }

        private void refreshContext(boolean selectionChanged) {
            // Unrelated focus changes should leave the IDE's tool window layout as it is.
            if (unavailable() || state == null) return;
            boolean sessionFocused = isAirSessionFocused();
            if (!selectionChanged && airFocused == sessionFocused) return;
            airFocused = sessionFocused;

            // Preserve the current preview when Air or an unrelated split takes focus.
            var file = visibleComponent();
            if (file != null) {
                component = file;
                if (panel != null) panel.select(Path.of(file.getPath()));
            }

            // Start the runtime only after its component has been set.
            state.updateContext(file != null, airFocused);
            apply();
        }

        private VirtualFile visibleComponent() {
            // Prefer a Svelte file in the active split and otherwise keep a visible component.
            var selected = FileEditorManager.getInstance(project).getSelectedFiles();
            if (selected.length > 0 && isSvelte(selected[0])) return selected[0];

            // Each split contributes only its selected tab to this list.
            if (isSvelte(component) && Arrays.asList(selected).contains(component)) return component;
            return Arrays.stream(selected).filter(VisibilityController::isSvelte).findFirst().orElse(null);
        }

        private boolean isAirSessionFocused() {
            // Let users interact with a preview kept open by Air.
            var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
            if (focus == null) return false;
            if (airFocused && window.isVisible() && SwingUtilities.isDescendingFrom(focus, window.getComponent())) return true;

            // Air supplies this data key in both editor and tool window sessions.
            var context = DataManager.getInstance().getDataContext(focus);
            return CommonDataKeys.PROJECT.getData(context) == project && AIR_SESSION.getData(context) != null;
        }

        private static boolean isSvelte(VirtualFile file) {
            return file != null && "svelte".equals(file.getExtension());
        }

        private void windowVisibilityChanged(boolean hideAction) {
            if (unavailable() || state == null) return;
            state.windowVisibilityChanged(window.isVisible(), hideAction);
            apply();
        }

        private void apply() {
            // Save the preference and keep active runtime state independent of panel visibility.
            PropertiesComponent.getInstance(project).setValue("svelte-preview.enabled", Boolean.toString(state.isEnabled()));
            if (panel != null) panel.setRuntimeActive(state.isRuntimeActive());

            // Record desired visibility in the state before synchronous native notifications arrive.
            if (window.isVisible() == state.isVisible()) return;
            if (state.isVisible()) window.show();
            else window.hide();
        }

        private boolean unavailable() {
            return project.isDisposed() || window.isDisposed();
        }
    }
}
