### Highlights
- **Pre-release (`1.2.0` line):** Introduces the headless Apiro MCP server (`apiro-mcp`), signed license and quota enforcement, CLI updater/sync, and scenario auto-layout and navigation improvements.
- **Note for existing MCP users:** Rebuild or update `apiro-cli` alongside Apiro Desktop and restart active MCP sessions to pick up the new MCP tools, license checks, and `autoApplySkipReason` diagnostics.

### Fixes since `v1.2.0-rc.1`
- **Windows CLI detection:** Opening **Settings > MCP access** when Apiro CLI is not installed no longer launches a second Apiro Desktop window.
- **Pre-release CLI install & updates:** Pre-release Desktop builds now install and update to the matching CLI pre-release tag instead of falling back to an older stable release.
- **CLI version & banner status:** CLI detection now reads the installed CLI version from `help` output, waits until MCP is activated before checking, and clears the error indicator immediately after installing CLI.

### MCP server & tools (`apiro-mcp`)
- **New headless MCP module:** Added orient, inspect, debug, mock, execute, proposal, coverage, and folder tools plus built-in prompts, secret redaction, policy engine, and audit logging.
- **CLI integration:** Added `apiro mcp` commands (`serve`, `status`, `config`, `doctor`, `fingerprint`) and shared workspace helpers.
- **Proposal validation & snapshots:** Added pre-flight body validation, `resolvedSteps` snapshots, token mismatch warnings, and explicit `autoApplySkipReason` diagnostics instead of silently falling back to `PENDING`.
- **Execution & insight fixes:**
  - Masked literal passwords, tokens, form fields, and query secrets while preserving `${var}` placeholders.
  - Skipped `END` steps in `MISSING_STEP_REQUEST` checks and counted variables used via inherited/carried auth, overrides, and branch conditions.
  - Added redacted request/response details on failed scenario steps and timing breakdowns (`totalMillis`, `stepSumMillis`, `overheadMillis`, `configuredDelayMillis`, `wallMillis`).
  - Scoped flaky step detection to the same environment.
  - Added coverage manifest status (`manifestLoaded`, `linkedManifestEndpoints`, `manifestNote`) and optional doc-route/pattern exclusions.
  - Added mock token revocation on 2xx logout/revoke calls (returning `401` until reset).

### MCP licensing, quotas & access controls
- **Signed license enforcement:** Verifies signed `.fxs` licenses with plan limits, restriction flags, `maxProjects`, and feature-level permissions (`mcp`, `mcp-mock`, `mcp-execute`, `mcp-write`, `mcp-auto-apply`, `mcp-unsafe`, `mcp-http`).
- **Daily quotas & concurrency:** Enforces daily usage limits (resetting at `00:00 UTC`), tool-wide rate limits, concurrent client slot limits, and device-bound license expiration.

### Desktop & MCP Access UX
- **Settings & MCP Access redesign:** Enlarged Settings dialog (`1000×600`), added card-based MCP Access layout with semantic license badges, limit chips, daily usage meters, numbered setup flow, framed quick-setup snippet with copy feedback, and viewport scroll padding so borders and `Save policy` never clip.
- **Faster Settings & live refresh:** Lazy-loaded `Editor`, `Plugins`, and `MCP access` tabs with centered loading spinners, moved MCP loading off the JavaFX thread, deferred `policyEditor` creation, and added a compact `Refresh` button with timestamp in `Today (UTC)`.
- **CLI detector, updater & notifications:** Added Desktop-to-CLI detection and updates (`windows-x64`, `macos-arm64`, `linux-amd64`), plus in-app and tray notifications for MCP proposals.
- **Consistent auto-apply gating:** Aligned `McpAccessPage` and `ProposalReviewDialog` with runtime `mcp-auto-apply` license checks and clear inline warnings/tooltips.

### Scenarios & canvas
- **Flow & variables:** Added `END`/ground flow support, scenario overrides, and updated scenario variable definitions for MCP.
- **Auto-layout modes:** Added `WRAP`, `HORIZONTAL`, and `VERTICAL` scenario auto-layout modes with a persisted toolbar toggle, wrap gutter routing, and vertical right-side back arcs.
- **Figma-style canvas controls:** Scroll/two-finger trackpad pans horizontally and vertically, `Shift+scroll` pans horizontally, and `Ctrl/Cmd+scroll` or pinch zooms smoothly toward the cursor.