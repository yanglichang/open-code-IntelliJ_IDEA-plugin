# IntelliJ IDEA Plugin for OpenCode

## Build

```powershell
$env:JAVA_HOME = "C:\Users\Windows\.jdks\jdk-21.0.10"
$env:CLASSPATH = "D:\open_ai_plugin\gradle\wrapper\gradle-wrapper.jar"
.\gradlew.bat compileKotlin
```

- **JDK 21 is mandatory**. System `java` defaults to JDK 8; JBR (JDK 25) fails. Set `$env:JAVA_HOME` and `$env:CLASSPATH` as above.
- Plugin ID `com.github.opencode.intellij` must be identical in `build.gradle.kts` and `src/main/resources/META-INF/plugin.xml`. Mismatch causes silent runtime failures.
- IntelliJ Platform Gradle Plugin pinned to **2.3.0** (2.16+ requires Gradle 9). First build downloads IC-2024.3 (~1GB).
- **Do not use `runIde`** — it blocks indefinitely. Use `compileKotlin` for build verification.
- No tests. No CI.
- `OPENCODE_PATH` env var can override CLI auto-detection.

## Architecture

A thin client: spawns `opencode serve` as subprocess, talks to it via HTTP REST + SSE.

| Package | Role |
|---------|------|
| `cli/` | Detect `opencode` binary on PATH/fixed-paths; auto-install via npm/bun/brew/choco/scoop (npm package `opencode-ai`) |
| `server/` | Spawn `opencode serve` lifecycle (port range 4096-4116), health-check, auto-restart (3 max) |
| `client/` | `OpenCodeClient` (Ktor OkHttp), `EventHandler` (SSE), `Types.kt` (DTOs), `OpenCodeClientHolder` (project service singleton) |
| `ui/jcef/` | `JcefChatPanel` (main UI, commands, SSE rendering), `ChatBridge` (Java↔JS via JBCefJSQuery) |
| `ui/` | `OpenCodeToolWindowFactory` (entrypoint), `ChatPanel` (legacy, uses `sendMessage` not `promptAsync`), `SwingContext.kt` (suspend function bridging EDT) |
| `ui/session/` | `SessionManager` (CRUD, multi-session state) — distinct from `server/ServerManager` |
| `ui/permission/` | `PermissionHandler` — **deprecated**, EventHandler handles all permissions now |
| `settings/` | `OpenCodeApplicationSettings` (PersistentStateComponent), `OpenCodeProjectSettings` |
| `actions/` | Editor context menu actions + command palette actions |

### Startup flow

1. `OpenCodeStartupActivity.execute()` fires on project open — shows notification + activates tool window
2. Tool window opens → `OpenCodeToolWindowFactory.createToolWindowContent` → `initializeOpenCode()` coroutine (`Dispatchers.Default`)
3. `CliDetector.detect()` → `CliInstaller.install()` if missing
4. `ServerManager.start(cliPath)` → spawns `opencode serve --port N --hostname 127.0.0.1`, sets `OPENCODE_SERVER_PASSWORD` env var
5. Health check → `GET /global/health` (basic auth: `opencode:<password>`), 20 retries × 500ms
6. Creates `OpenCodeClient` → stores in `OpenCodeClientHolder` → creates `EventHandler` → creates `JcefChatPanel`
7. `EventHandler.startListening()` subscribes to SSE `GET /event`

### Message flow

1. JS `callKotlin('sendMessage', text)` → `ChatBridge` → `JcefChatPanel.handleSendMessage()`
2. Regular messages: `client.promptAsync()` (POST `/session/{id}/prompt_async`, returns 204)
3. AI response streams via SSE events → `EventHandler` → `JcefChatPanel.onMessagePartDelta()` etc.
4. `ChatBridge.appendStreamChunkJs()` / `endStreamingJs()` update the JCEF browser in real-time

### Slash commands

Built-in commands use **dedicated API endpoints**, not `POST /command`:

| Command | API call | Critical note |
|---------|----------|---------------|
| `/help` | Client-side only | No API call |
| `/model` | Dialog → `client.sendCommand(sid, "model", ref)` | EDT dialog for picker |
| `/share` | `client.shareSession(sid)` | Returns Session with `share.url` |
| `/clear` | `client.createSession()` | Does NOT delete old session |
| `/undo` | `client.revertMessage(sid, msgId)` | EDT confirmation dialog |
| `/abort` | `client.abortSession(sid)` | |
| `/fork` | `client.forkSession(sid)` | Creates new tab from current |
| Any other `/xxx` | `client.sendCommand(sid, cmd, args)` | If response empty, falls back to SSE rendering with 15s timeout |

`ExecuteCommandRequest.arguments` is non-null `String` (default `""`), `model` is `String?` in `"providerID/modelID"` format.

## API client

`OpenCodeClient` uses Ktor `HttpClient(OkHttp)` with:
- Basic auth (`opencode:<password>`) on every request
- `kotlinx.serialization` JSON: `ignoreUnknownKeys=true`, `coerceInputValues=true`
- 300s request/socket timeout, 10s connect timeout
- SSE stream via `eventStream(): Flow<String>` — parses `data:` lines from `text/event-stream`

### SSE events

Events arrive as `{"type":"...","properties":{...}}`. The `properties` object uses source JSON field names (camelCase exactly as below — not snake_case):

| Event | Properties | Handler |
|-------|-----------|---------|
| `message.part.delta` | `sessionID`, `messageID`, `partID`, `field`, `delta` | Stream text chunks |
| `message.updated` | `sessionID`, `info` | End streaming, hide loading |
| `session.status` | `sessionID`, `status` | busy→loading, idle→hide loading |
| `permission.asked` | `permissionID`, `sessionID`, `tool`, `description` | Show permission prompt |
| `session.created` | `sessionID`, `info` | Add session tab |

SSE auto-reconnects up to 5 retries with exponential backoff. Timeouts are expected and trigger immediate reconnect.

### Type quirks

- `Provider.models` is **`Map<String, ModelInfo>`**, not `List`
- `ProvidersResponse` wraps the providers list (`{"providers":[...]}`)
- `Session` has optional `share: SessionShare?` with `url`

## JCEF chat page

`chat.html` is a standalone SPA in `src/main/resources/opencode-chat/`. JS bridge methods live on `window.*`.

- Always escape JS string arguments with `escapeJs()` (handles `\`, `'`, `\n`, `\r`).
- `ChatBridge.init()` uses `CefLoadHandler` → `onLoadEnd` → `injectBridge()` because `JBCefJSQuery.inject()` returns a JS expression string, not an array.
- Handler callback must return `null` (not `JBCefJSQuery.Response.ok()` — that method doesn't exist).

## Settings

`OpenCodeApplicationSettings` implements `PersistentStateComponent<State>`. Do **not** add a public `var state` — Kotlin synthesizes `getState()` which clashes with the interface. Use `private var _state` with `fun update(block: State.() -> Unit) { block(_state) }`.

## Known pitfalls

- **`JBCefJSQuery.inject(param)` returns `String`** — the full JS expression. Never index it as `[0]`.
- **`PermissionHandler` is deprecated.** It creates a duplicate SSE subscription separate from `EventHandler`. Do not create new instances.
- **`swingContext(block)` is a suspend function** (`SwingContext.kt`). Cannot be called from non-coroutine `EventListener` overrides. Use `SwingUtilities.invokeLater` instead.
- **EDT violations**: `DialogWrapper` constructors must run on EDT. Use `withContext(Dispatchers.Main)` for dialogs.
- **`JcefChatPanel` constructor requires an `EventHandler`** — it registers as an EventListener.
- **Legacy `ChatPanel`** at `ui/ChatPanel.kt` uses `sendMessage` (synchronous) not `promptAsync`. Do not confuse with `JcefChatPanel`.

## Logging

Every class uses `Logger.getInstance(ClassName::class.java)`. Rules:
1. **Method entry**: log method name + key params at `WARN` level (visible in `idea.log` by default)
2. **Success/result paths**: log outcome (e.g., `parts.size`, `sessionId`, `response code`)
3. **Error paths**: `logger.error()` with full exception
4. Format: `[ClassName] methodName: key=value key2=value`
