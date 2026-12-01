package dev.sveltepreview;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.javascript.nodejs.interpreter.NodeJsInterpreterRef;
import com.intellij.openapi.project.Project;

enum PreviewRuntime {
    NODE("Node.js", "svelte-preview.node", "node"),
    BUN("Bun", "svelte-preview.bun", "bun");

    static final String SETTING = "svelte-preview.runtime";

    private final String label;
    private final String interpreterSetting;
    final String defaultInterpreter;

    PreviewRuntime(String label, String interpreterSetting, String defaultInterpreter) {
        this.label = label;
        this.interpreterSetting = interpreterSetting;
        this.defaultInterpreter = defaultInterpreter;
    }

    static PreviewRuntime selected(PropertiesComponent settings) {
        return BUN.name().equals(settings.getValue(SETTING)) ? BUN : NODE;
    }

    String interpreter(PropertiesComponent settings) {
        return settings.getValue(interpreterSetting, defaultInterpreter);
    }

    void saveInterpreter(PropertiesComponent settings, String interpreter) {
        settings.setValue(interpreterSetting, interpreter, defaultInterpreter);
    }

    GeneralCommandLine command(Project project, String interpreter) throws ExecutionException {
        // Leave mode-specific .env loading to Vite when Bun runs the preview entry point.
        if (this == BUN) return new GeneralCommandLine(interpreter).withParameters("--no-env-file");

        // Keep resolving saved Node.js interpreter references through the IDE.
        var node = NodeJsInterpreterRef.create(interpreter).resolveAsLocal(project);
        return new GeneralCommandLine(node.getInterpreterSystemDependentPath());
    }

    @Override
    public String toString() {
        return label;
    }
}
