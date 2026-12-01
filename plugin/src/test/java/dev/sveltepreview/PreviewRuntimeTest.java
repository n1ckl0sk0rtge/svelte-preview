package dev.sveltepreview;

import com.intellij.execution.ExecutionException;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class PreviewRuntimeTest {
    @Test
    public void bunUsesTheConfiguredExecutableAndLeavesEnvLoadingToVite() throws ExecutionException {
        // Paths chosen in Settings can contain spaces and must be passed as a single executable.
        String executable = Path.of("custom runtime", "bun").toString();
        var command = PreviewRuntime.BUN.command(null, executable);

        // Bun must receive the environment flag before the preview entry point is appended.
        assertEquals(executable, command.getExePath());
        assertEquals(List.of("--no-env-file"), command.getParametersList().getList());
    }
}
