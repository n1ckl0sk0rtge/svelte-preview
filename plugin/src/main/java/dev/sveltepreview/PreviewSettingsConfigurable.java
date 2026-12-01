package dev.sveltepreview;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.execution.ExecutionException;
import com.intellij.javascript.nodejs.interpreter.NodeJsInterpreterField;
import com.intellij.javascript.nodejs.interpreter.NodeJsInterpreterRef;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;

public final class PreviewSettingsConfigurable implements Configurable {
    private final Project project;
    private ComboBox<PreviewRuntime> runtime;
    private NodeJsInterpreterField node;
    private TextFieldWithBrowseButton bun;
    private JBLabel runtimeDetails;
    private int detailsGeneration;

    public PreviewSettingsConfigurable(Project project) {
        this.project = project;
    }

    @Override
    public String getDisplayName() {
        return "Svelte Preview";
    }

    @Override
    public JComponent createComponent() {
        // Keep the IDE's Node.js discovery and let Bun use a PATH entry or a chosen executable.
        runtime = new ComboBox<>(PreviewRuntime.values());
        node = new NodeJsInterpreterField(project, false);
        bun = new TextFieldWithBrowseButton();
        bun.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
            .withTitle("Select Bun Executable"));
        runtimeDetails = new JBLabel(" ", UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
        runtimeDetails.setCopyable(true);
        runtimeDetails.setVerticalAlignment(SwingConstants.TOP);
        node.addChangeListener(this::updateRuntimeDetails);

        // Show the interpreter control and help for the selected runtime.
        var nodeLabel = new JBLabel("Node.js interpreter:");
        nodeLabel.setLabelFor(node.getChildComponent());
        var nodeForm = FormBuilder.createFormBuilder()
            .addLabeledComponent(nodeLabel, node)
            .addComponentToRightColumn(runtimeDetails)
            .addComponentToRightColumn(new JBLabel("Requires Node.js 22.12+ on the 22.x line, or Node.js 24+."), 8)
            .getPanel();
        var bunForm = FormBuilder.createFormBuilder()
            .addLabeledComponent("Bun executable:", bun)
            .addComponentToRightColumn(new JBLabel("Requires Bun 1.4.5+. Enter a full path or use bun from PATH."), 8)
            .getPanel();
        var cards = new CardLayout();
        var interpreterForms = new JPanel(cards);
        interpreterForms.add(nodeForm, PreviewRuntime.NODE.name());
        interpreterForms.add(bunForm, PreviewRuntime.BUN.name());
        runtime.addActionListener(event -> {
            var selected = selectedRuntime();
            cards.show(interpreterForms, selected.name());
            if (selected == PreviewRuntime.NODE) updateRuntimeDetails(node.getInterpreterRef());
        });

        // Keep the restart instructions visible for both choices.
        var form = FormBuilder.createFormBuilder()
            .addLabeledComponent("Runtime:", runtime)
            .addComponent(interpreterForms, 8)
            .addComponent(new JBLabel("After changing the runtime, choose Restart from the preview's gear menu."), 8)
            .getPanel();
        var panel = new JPanel(new BorderLayout());
        panel.add(form, BorderLayout.NORTH);
        reset();
        return panel;
    }

    private PreviewRuntime selectedRuntime() {
        return runtime.getSelectedItem() == PreviewRuntime.BUN ? PreviewRuntime.BUN : PreviewRuntime.NODE;
    }

    private String nodeInterpreter() {
        return node.getInterpreterRef().getReferenceName();
    }

    private String bunExecutable() {
        String executable = bun.getText().strip();
        return executable.isEmpty() ? PreviewRuntime.BUN.defaultInterpreter : executable;
    }

    private void updateRuntimeDetails(NodeJsInterpreterRef reference) {
        // Resolve the full path and version without blocking the Settings dialog.
        if (runtimeDetails == null || project.isDisposed() || selectedRuntime() != PreviewRuntime.NODE) return;
        int ticket = ++detailsGeneration;
        runtimeDetails.setText(" ");
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                var interpreter = reference.resolveAsLocal(project);
                String path = interpreter.getInterpreterSystemDependentPath();
                interpreter.provideCachedVersionOrFetch(version ->
                    showRuntimeDetails(ticket, version == null ? path : path + " (v" + version + ")"));
            } catch (ExecutionException error) {
                showRuntimeDetails(ticket, error.getMessage());
            }
        });
    }

    private void showRuntimeDetails(int ticket, String text) {
        // Ignore stale detection results after a selection change or the dialog has closed.
        ApplicationManager.getApplication().invokeLater(() -> {
            if (runtimeDetails != null && detailsGeneration == ticket && !project.isDisposed()) {
                runtimeDetails.setText(text);
                runtimeDetails.setToolTipText(text);
            }
        }, ModalityState.any());
    }

    @Override
    public boolean isModified() {
        // Compare both interpreter choices so each can be remembered across runtime switches.
        if (runtime == null) return false;
        var settings = PropertiesComponent.getInstance(project);
        return selectedRuntime() != PreviewRuntime.selected(settings)
            || !nodeInterpreter().equals(PreviewRuntime.NODE.interpreter(settings))
            || !bunExecutable().equals(PreviewRuntime.BUN.interpreter(settings));
    }

    @Override
    public void apply() {
        // Save the active runtime and the separate executable preference for each runtime.
        var settings = PropertiesComponent.getInstance(project);
        settings.setValue(PreviewRuntime.SETTING, selectedRuntime().name(), PreviewRuntime.NODE.name());
        PreviewRuntime.NODE.saveInterpreter(settings, nodeInterpreter());
        PreviewRuntime.BUN.saveInterpreter(settings, bunExecutable());
    }

    @Override
    public void reset() {
        // Restore the saved choice before asking the IDE for Node.js version details.
        if (runtime == null) return;
        var settings = PropertiesComponent.getInstance(project);
        runtime.setSelectedItem(PreviewRuntime.selected(settings));
        var reference = NodeJsInterpreterRef.create(PreviewRuntime.NODE.interpreter(settings));
        node.setInterpreterRef(reference);
        bun.setText(PreviewRuntime.BUN.interpreter(settings));
        updateRuntimeDetails(reference);
    }

    @Override
    public void disposeUIResources() {
        runtime = null;
        node = null;
        bun = null;
        runtimeDetails = null;
        detailsGeneration++;
    }
}
