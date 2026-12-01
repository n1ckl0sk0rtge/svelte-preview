// The gallery recreates its own frames when it reloads. Standalone frames still listen for edits.
if (!window.frameElement?.hasAttribute('data-preview-gallery-frame')) {
  import.meta.hot?.on('svelte-preview:reload', () => window.location.reload());
}
