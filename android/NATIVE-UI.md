# Native UI (Compose) — API map + phases

Owner order 2026-12-29: native UI "build like muse app" (structure/anatomy
reference only, no branding/assets). WebView stays as fallback for
graph/plugins/settings until native equivalents land.

## Local API surface used (server on 127.0.0.1:43117, header X-LH-Android-Token)

| Need | Endpoint | Shape |
|---|---|---|
| Session list | `GET /api/chats` | `{chats:[{id,title,kind,updatedAt,messageCount,phase,pendingQuestion,busy,settings?}]}` |
| Create session | `POST /api/chats` | `{title?,kind?:"teach"\|"practice"}` → `{id,title}`; model stamped from strong slot |
| History | `GET /api/chats/:id` | record + `messages` (native agent messages), `turnInFlight`, `coverage`, `pricing` |
| Send + stream | `POST /api/chat` | `{chatId,input:{type:"text",text}}` → SSE `data: {type,message?}`; `message_update` carries FULL partial assistant message (replace, never assemble deltas); `data: [DONE]` ends; 409 = turn running, retry same body; error event `{type:"error",errorText}` |
| Answer question | `POST /api/chat` | `{chatId,input:{type:"answer",toolCallId,answer}}` (Phase B) |
| Models | `GET /api/models` | `{models:[{id,name,provider,supportedLevels,...}],defaults,slots,providers}` |
| Per-session model | `PUT /api/chats/:id/settings` | replace-whole `{model:{provider,id},thinkingLevel?}` |
| Providers/keys | `GET /api/keys` | `{keys:[...masked],providers:[{id,envVar,label}]}` |
| Save key | `PUT /api/keys/:envVar` | `{value}` shape-gated, immediate |
| Custom endpoint | `GET/POST/PATCH /api/custom-provider` | discover/manual connect (Phase B form) |
| Settings | `GET /api/settings`, `PUT /api/settings/:section` | Phase C |
| Graph | `GET /api/graph` | Phase C (WebView until then) |

Message content parts: `{type:"text",text}`, `{type:"thinking",thinking}`,
`{type:"toolCall",id,name,arguments}`; roles user/assistant/toolResult/custom.
User content may be a plain string.

## Phases
- **A (android.4)**: shell, drawer (search, grouped sessions, new teach/practice),
  chat stream + composer pill (model chip, mic/attach stubs), SSE streaming,
  lightweight markdown (headings/bold/italic/code/lists; math shown as styled
  text — KaTeX card fallback deferred), tool cards generic, provider setup
  sheet (searchable, key save), model picker sheet, overflow (Share logs /
  WebView fallback / Exit), splash → native (no WebView flash).
- **B**: prediction/question cards native (answer input event), lesson
  progress + TEACH/PRACTICE segmented, custom-endpoint form, attach/mic.
- **C**: settings + graph native or embedded; plugin UI stays WebView.

Deps kept minimal: Compose BOM + Material3 + icons-core; HTTP via
HttpURLConnection + org.json (no OkHttp/Ktor, no markdown lib).
