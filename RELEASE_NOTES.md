### New features
- **Code editor settings (`Settings > Editor`):** You can now set the font family and size, tab size, spaces or tabs, line numbers, current-line highlighting, per-language formatters, custom keywords, and syntax and UI color overrides that follow the theme. Edit them in a card-based form, or in the `JSON (settings)` tab, which has syntax highlighting and live diagnostics.
- **XML and HTML support:** Added syntax highlighting, pretty-printing (`XmlPretty`) and formatting for XML and HTML on Desktop and in the CLI (`send` output and body editors).
- **Header autocompletion:** Header names and values are now suggested in request headers, mock rules, scenario headers and header settings.
- **Body validation:** Request, mock and scenario body editors now show diagnostics as you type.
- **Scenario Data page:** A new page for managing scenario variables and datasets.

### Scenarios and diagram
- **Arrow-key navigation:** Use the arrow keys to move the active step in the scenario diagram.
- **Snapshot override and links:** Snapshot override is now on by default. Variable data links are limited to direct outgoing steps and active inbound links.
- **Branching and step auth:**
  - A branching step can now take the `else` branch when the only problem is an extractor miss on a response that doesn't feed that branch.
  - Stale extracted values are cleared when extraction fails.
  - When a step overrides auth, inherited `API_KEY` headers are removed.
- **Stop indicator:** A step that stops on an error no longer highlights a branch as taken.

### Fixes and improvements
- **Project Doctor:** Now reports more errors and warnings, both on Desktop and through `apiro doctor`.
- **Query encoding and XML variables:** Fixed query parameter encoding and variable reference resolution in XML bodies.
- **Body validation:** Fixed validation so it behaves consistently across all body editors.
- **Copy and paste:** Added `SafePaste` handling to fix copy and paste problems in code editors.
- **Open on create:** New requests, imports and scenarios now open right away.
- **Plugin themes:** If a plugin theme names an unknown `editorBase` (such as `nord`), the editor falls back to a registered dark or light base theme. Theme IDs are cached only after registration succeeds.
- **Installer and update dialog:** The Windows installer now installs per user and no longer asks for a directory. Also fixed display issues in the Update dialog.