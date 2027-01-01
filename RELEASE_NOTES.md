### Highlights
- **Pre-release (`1.2.0` line):** Introduces the headless Apiro MCP server (`apiro-mcp`), signed MCP licensing and quota enforcement, CLI updater/sync, and scenario auto-layout and navigation improvements.
- **Note for existing MCP users:** Rebuild or update `apiro-cli` alongside Apiro Desktop and restart active MCP sessions to pick up the new MCP tools, licensing checks, and `autoApplySkipReason` diagnostics.

### MCP server & tools (`apiro-mcp`)
- **New headless MCP module:** Added orient, inspect, debug, mock, execute, proposal, coverage, and folder tools plus built-in prompts, secret redaction, policy engine, and audit logging.
- **CLI integration:** Added `apiro mcp` commands (`serve`, `status`, `doctor`) and moved shared workspace helpers into `apiro-core/service/workspace`.
- **Proposal validation & snapshots:** Added pre-flight body validation, `resolvedSteps` snapshots, token mismatch warnings, and explicit `autoApplySkipReason` diagnostics instead of silently falling back to `PENDING`.
- **Execution & insight fixes:**
  - Masked literal passwords, tokens, form fields, and query secrets while preserving `${var}` placeholders.
  - Skipped `END` steps in `MISSING_STEP_REQUEST` checks and counted variables used via inherited/carried auth, overrides, and branch conditions.
  - Added redacted request/response details on failed scenario steps and timing breakdowns (`totalMillis`, `stepSumMillis`, `overheadMillis`, `configuredDelayMillis`, `wallMillis`).
  - Scoped flaky step detection to the same environment.
  - Added coverage manifest status (`manifestLoaded`, `linkedManifestEndpoints`, `manifestNote`) and optional doc-route/pattern exclusions.
  - Added mock token revocation on 2xx logout/revoke calls (returning `401` until reset).

### MCP licensing, quotas & security
- **RS256 licensing & key rotation:** Verified signed `.fxs` license tokens using classpath `license/keys.json` and bundled public key PEMs (`apiro-default.pem`) for Java-free key rotation.
- **Signed limits & v2 features:** Enforced numeric ceilings, restriction flags, `maxProjects`, and v2 granular features (`mcp-mock`, `mcp-execute`, `mcp-auto-apply`, `mcp-unsafe`) while keeping legacy v1 compatibility.
- **Hardened daily quotas & concurrency:** Added file-locked `~/.apiro-cli/mcp-usage.json` with UTC rollover, `ClockGuard` rollback floor, and SHA-256 integrity checks; enforced tool-wide rate limits, concurrent client slot locks (`ClientSlotLock`), and `ONLINE` token `exp` TTL.

### Desktop & MCP Access UX
- **Settings & MCP Access redesign:** Enlarged Settings dialog (`1000×600`), added card-based MCP Access layout with semantic license badges, limit chips, daily usage meters, numbered setup flow, framed quick-setup snippet with copy feedback, and viewport scroll padding so borders and `Save policy` never clip.
- **Faster Settings & live refresh:** Lazy-loaded `Editor`, `Plugins`, and `MCP access` tabs with centered loading spinners, moved MCP loading off the JavaFX thread, deferred `policyEditor` creation, and added a compact `Refresh` button with timestamp in `Today (UTC)`.
- **CLI detector, updater & notifications:** Added `CliInstaller` / Desktop-to-CLI update checks (supporting `windows-x64`, `macos-arm64`, and `linux-amd64`), plus in-app and tray notifications for MCP proposals.
- **Consistent auto-apply gating:** Aligned `McpAccessPage` and `ProposalReviewDialog` with runtime `mcp-auto-apply` entitlement checks and clear inline warnings/tooltips.

### Scenarios & canvas
- **Flow & variables:** Added `END`/ground flow support, scenario overrides, and updated scenario variable definitions for MCP.
- **Auto-layout modes:** Added `WRAP`, `HORIZONTAL`, and `VERTICAL` scenario auto-layout modes with a persisted toolbar toggle, wrap gutter routing, and vertical right-side back arcs.
- **Figma-style canvas controls:** Scroll/two-finger trackpad pans horizontally and vertically, `Shift+scroll` pans horizontally, and `Ctrl/Cmd+scroll` or pinch zooms smoothly toward the cursor.