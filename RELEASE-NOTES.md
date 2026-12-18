# Release Notes

Release history for the **Taplink SDK for Android** (`com.sunmi:sunbay-taplink-sdk-android`).

Releases are listed newest first. Each entry highlights what changed for integrators — new APIs, breaking changes, bug fixes, and step-by-step migration notes.

> **Legend:** 🚀 New &nbsp;·&nbsp; 💥 Breaking &nbsp;·&nbsp; 🔧 Improved &nbsp;·&nbsp; 🐛 Fixed &nbsp;·&nbsp; 📦 Dependencies &nbsp;·&nbsp; 🧭 Migration

**Compatibility:** Min SDK Android API 24 (7.0) · Kotlin 1.7.10 · Java 8+

## Contents

- [v1.1.1](#v111) — Store-and-Forward (SAF), resultDisplay, surcharge rate, signature Skip, and connection recovery fixes
- [v1.1.0](#v110) — Timeout configuration, GET_TERMINAL_INFO error passthrough, and LAN reconnect fixes
- [v1.0.10](#v1010) — Explicit connection selection, dependency-free JSON, and reconnect hardening
- [v1.0.9](#v109) — CROSS_DEVICE / ON_DEVICE integration modes, `CrossDeviceStrategy`, Sub_Screen mode, `getTerminalInfo()`, LAN & cable stability fixes
- [v1.0.8](#v108) — LAN discovery & QR scan, signature/tip config source, Jackson migration
- [v1.0.7](#v107) — Unified callback model, transitive dependencies, merchant-less config
- [v1.0.6](#v106) — Tip config moves to the transaction request
- [v1.0.5](#v105) — Declines split out, callback adapters, status helpers
- [v1.0.4](#v104) — On-screen tips and suggested tip amounts
- [v1.0.3](#v103) — Type-safe `TaplinkClient` and request models
- [v1.0.2](#v102) — Internal cable/transport hardening
- [v1.0.1](#v101) — Cable modes unified under `CABLE`
- [v1.0.0](#v100) — Initial public release
- [Artifact verification](#artifact-verification)

---

## v1.1.1

**Released 2026-12-15** · SDK `1.1.1` (build code 19).

This version adds Store-and-Forward (SAF), result-page and signature controls, per-Sale tip adjustment and surcharge rates. It also changes how the SDK prepares payments and recovers connections. See the [integration guide](README.md) for examples.

### Migrating from v1.1.0

1. Update the dependency to `com.sunmi:sunbay-taplink-sdk-android:1.1.1`. Pair with Tapro v1.0.6 for the terminal features below.
2. Keep `ResultDisplay.AUTO` to show the result page. To skip it, call `config.setResultDisplay(ResultDisplay.SKIP)` before `TaplinkSDK.init(context, config)`.
3. Remove assignments to `DeviceInfo.sdkVersion`. Set `appVersion` for your own application. Generate a fresh 1–32 character ID for each new transaction, for example `java.util.UUID.randomUUID().toString().replace("-", "")`. For Abort, pass the original ID only.
4. Handle nullable amount fields. For SAF, distinguish local acceptance (`safStatus = APPROVED`, `transactionStatus = null`) from final approval. Tapro v1.0.6 keeps an omitted `safMode` online. For offline acceptance, enable Offline mode and explicitly request `OFFLINE_ONLY`.
5. Handle confirmed USB removal and LAN takeover as final disconnects. Preserve submitted payment IDs. On timeout `306`, query the original ID before deciding whether to retry. For retries after `307` or `308`, generate a new ID.

### 🚀 New — Store-and-Forward (SAF)

- Added terminal SAF configuration and status APIs on `TaplinkClient`: offline mode, SAF limits, and `AUTO` / `MANUAL` upload mode.
- Added `SaleRequest.safMode` (`ONLINE_ONLY` / `OFFLINE_ONLY`) and compatible
  `PaymentRequest.safMode`. Other transaction actions reject this field as an invalid parameter.
- Added offline-acceptance confirmation through the default
  `PaymentCallback.onOfflineAcceptanceRequired(...)` method. The decision is one-shot and expires;
  applications that do not override it leave the choice to Tapro's terminal policy. Current Tapro
  keeps Sale requests without `safMode` online, so this callback has no active Sale trigger yet.
- Added a six-field `SafPendingItem` local list and backend transaction history with
  `PaymentResult`. History filters use `transactionStatus`.
- Sale, query, single upload, task items, history, and final notifications share
  `PaymentResult`. `safStatus` records `APPROVED` local acceptance or `VOIDED` local void.
  Interface transaction status, result codes, timestamps, and credentials preserve their
  actual values. Missing optional fields remain absent in JSON and `null` in the SDK.
- Upload tasks expose eight fields including `finalCount`, `pendingCount`, final
  `PaymentResult` items, and operation errors. Register a `SafResultCallback` to receive `onFinalResult(PaymentResult)` notifications. Results are deduplicated by original transaction ID within an active subscription. After disconnection or timeout, use the query or upload task APIs to retrieve the final outcome.
- Query by original request ID checks retained local SAF first, then the existing backend.
  Unknown upload outcomes retain the original ID and terminal for query recovery. Final
  success and failure remove the local record after preserving the authoritative response.
- Confirmed local voids remain queryable until Tapro's pre-settlement cleanup. An eligible
  batch close proceeds to the gateway even if cleanup fails.
- Error `317` blocks batch close. Inspect `PaymentError.safPendingSummary`, upload pending items or void eligible local transactions, then retry batch close with the original batch request ID. Keep the upload recovery identifiers.
- The first public SAF contract replaces the earlier candidate SAF-only models and fields.
  Published ordinary payment constructor, copy, Java, and Kotlin signatures remain verified.

### 💥 Behavior changes at a glance

| Change | Effect | Action |
|---|---|---|
| `TaplinkConfig.resultDisplay` defaults to `AUTO` | Host (Tapro) result page is shown by default | Call `setResultDisplay(ResultDisplay.SKIP)` before `TaplinkSDK.init` if you want to skip the result page |
| `DeviceInfo.sdkVersion` is SDK-managed | Custom values are ignored | Remove custom assignments; use `appVersion` |
| Request-ID length | `transactionRequestId` longer than 32 characters is rejected locally (`302`) | Keep IDs within 32 characters |
| Physical USB detach | Reports `onDisconnected(213)` immediately | Handle 213 as final |
| Several request/config/model classes are no longer Kotlin data classes | `KClass.isData` is `false` | `copy`, `componentN`, `equals`, `hashCode`, `toString` and JVM signatures are retained; no action for most integrators |
| `TransactionAmount` core fields became nullable | `priceCurrency`, `transAmount`, and `orderAmount` are now nullable (`? = null`) | Add null checks in Kotlin callers reading these fields from partial or SAF responses |

### 🧭 Compatibility with earlier versions

- Existing single-device calls (`TaplinkSDK.init/connect/disconnect`, `TaplinkClient` requests, `execute`) keep their signatures.
- `TaplinkConfig`, `PaymentRequest`, `AbortRequest`, `BatchCloseRequest`, `SignatureConfig`, `DeviceInfo` and related models were converted from data classes to regular classes to support new fields; published constructors, `copy(...)`, `component1..n`, Kotlin and Java signatures are preserved and checked by the compatibility tests against the 1.1.0 consumer jar.
- `PaymentError` gains optional fields (`safPendingBlocked`, `safPendingSummary`, `operationId`, `uploadTaskId`, `terminalSn`); the published constructor is retained.
- `TransactionAmount.priceCurrency`, `transAmount`, and `orderAmount` are now nullable (`null` by default) to avoid deserialization failures on partial or SAF responses.
- Verified: the demo `app-compose` code from the 1.1.0 line and the `main` branch `app` / `app-compose` / `app-saf` modules compile against the 1.1.1 SDK without source changes.

### 🚀 New — Sale tip adjustment

- `TipConfig(allowTipAdjustment = true)` and the Java/Kotlin fluent setter control the Sale adjustment policy. The SDK signs explicit true and false and omits an unspecified switch. Tapro terminals that support sign-in policy use the sign-in setting when `useHostConfig = true` and the request switch otherwise. The terminal omits the processor field when the selected source has no value. Older terminals that support only the per-Sale switch use the request value in both modes. Only a switch without collection options can accompany `amount.tipAmount`. Requires a compatible Tapro.

### 🚀 New — Sale surcharge rate mode

- 🚀 `SurchargeConfig(useHostConfig, surchargeRate)` with `SaleRequest.Builder.setSurchargeConfig(...)` / `PaymentRequest.setSurchargeConfig(...)` lets a SALE send a surcharge **rate** instead of an amount. `surchargeRate` is a percentage (`BigDecimal("3.5")` = 3.5%) and is signed as a decimal string. With `useHostConfig = true` Tapro uses the surcharge rate configured on the terminal and `surchargeRate` is ignored.
- Tapro 1.0.6 calculates the surcharge as `(orderAmount + taxAmount + customFee)` (minor units) × rate, rounded down to a whole minor unit, and returns it in the result `amount.surchargeAmount`; the result total includes it. Existing amount-based surcharge behavior remains unchanged. When specifying a surcharge rate, omit `amount.surchargeAmount`, including an explicit zero value. When the terminal has no surcharge rate configured or the result is 0, no surcharge is applied and the sale continues. Neither the SDK nor Tapro enforces a rate cap; integrators remain responsible for a lawful rate.
- `surchargeConfig` is mutually exclusive with `amount.surchargeAmount` (a value of 0 also counts as set), only SALE accepts it, and `useHostConfig = false` requires a rate greater than 0. Violations are rejected locally (`TransactionRequestValidationException` from `SaleRequest.Builder.build()`, `302` from `execute()`). Amount mode and `PostAuthRequest.surchargeAmount` are unchanged; no new error codes.
- 🚀 `PaymentCallback.onSurchargeRemovalRequired(info, decision): Boolean` (default `false`). When Tapro detects a Debit card on a surcharged SALE, return `true` to show your own prompt and answer through `SurchargeRemovalDecision.accept()` (remove the surcharge and continue) or `reject()` (cancel). The Tapro terminal dialog stays open; the side that answers first is applied, the other answer is ignored, and no answer within `info.timeoutSeconds` (60) cancels the sale. `PaymentEvent.SurchargeRemovalResolved` (outcome and `resolvedBy`) is delivered through `onProgress` so you can close your prompt. Returning `false` keeps the terminal dialog only, without a window. Callbacks may run on a background thread. Cloud mode uses the terminal dialog only.
- 🔧 Additive API only: published constructors, `copy(...)` and `componentN` of `PaymentRequest` / `SaleRequest` are unchanged; `surchargeConfig` is a separate property included in `equals`/`hashCode`/`toString` and snapshotted at submission.
- Requires Tapro 1.0.6; older Tapro builds ignore `surchargeConfig`. Tapro 1.0.6 also records card type during `Auth` so `PostAuth` (Capture) removes Debit card surcharge consistently.

### 🚀 New — Signature page Skip button

- 🚀 `SignatureConfig.allowSkip` (`Boolean?`, default `null`) controls the **Skip** button on the Tapro on-screen signature page. Set it with the chainable `setAllowSkip(...)` from Kotlin or Java, e.g. `SignatureConfig.onScreen().setAllowSkip(false)`. `null` or `true` shows Skip; `false` hides Skip and blocks the back key, so the cardholder must sign.
- It only controls the button. Whether a signature is captured, where, and above which amount is unchanged (`useHostConfig`, `entryLocation`, `threshold`, or the host configuration). It applies the same way with `useHostConfig = true`; when no on-screen signature page is shown it has no effect. Validation and supported request types (Sale, Auth, non-referenced Refund) are unchanged; no new error codes.
- With `false`, a cardholder who cannot or will not sign keeps the terminal on the signature page: ABORT is rejected at that stage and restarting the terminal is the only way out, with no guarantee about the transaction state afterwards. A SAF (offline) sale left unsigned is discarded on restart and is not forwarded. On timeout (306) call `query()` before deciding; never resend. When retrying after 307/308 with a new `transactionRequestId`, set `allowSkip` again. Tapro treats any JSON value other than `true`/`false` as not set.
- Effective from Tapro 1.0.6; earlier Tapro versions ignore it. The SDK does not check the Tapro version.
- 🔧 `SignatureConfig` is now a regular class instead of a data class. The published constructors, `copy(...)`, `component1..3`, static factories and their JVM signatures are retained (checked against the previous build); `equals`/`hashCode`/`toString` include `allowSkip`, and are unchanged when it is `null`. Kotlin reflection `isData` is now `false`. The SDK snapshots `signatureConfig` when a request is submitted, so later `setAllowSkip` calls do not affect it.
-

### 🚀 New — Result page display (resultDisplay)

- 🚀 `TaplinkConfig.resultDisplay` (`ResultDisplay.AUTO` / `ResultDisplay.SKIP`, chainable `setResultDisplay`) controls whether the Host (Tapro) shows its transaction result page. It is snapshotted at `TaplinkSDK.init` like `timeout`, applies to every transaction request of that SDK instance, and there is no per-request override.
- 🚀 The default is `AUTO`: integrators that do not configure it keep showing the Host result page. To skip the Host result page, call `TaplinkConfig(...).setResultDisplay(ResultDisplay.SKIP)` before `TaplinkSDK.init`. With `SKIP` the Host hides result content, finishes printing (including the reprint dialog), waits for card removal, and only then navigates away and returns the final result.
- 🔧 Transaction requests always carry `resultDisplay` in `bizData` (`"AUTO"` or `"SKIP"`); control and sub-screen frames do not. Older Hosts ignore the unknown key and keep showing the result page.
- Callback semantics, error codes and amounts are unchanged; `onSuccess` still does not mean approved, so keep checking `isSuccess()` / `isProcessing()` / `isFailed()`.
-

### 💥 Changed — SDK version reporting

- SDK transaction requests automatically include the initiating SDK build version at `deviceInfo.sdkVersion`, before signing.
- 💥 `DeviceInfo.sdkVersion` is SDK-managed and read-only. Legacy constructor/copy version inputs and the deprecated `setSdkVersion` method retain their signatures but have no effect. Remove custom version assignments; use `appVersion` for the integrator app version.
- Tapro must preserve the received version independently of its own SDK dependency and forward it at `reqHead.semiIntegratedAppInfo.sdkVersion`. Upgrade Host handling before adopting the changed model; preserve original metadata for delayed SAF uploads.
-

### 🔧 Improved — Pre-payment initialization

- When a connected terminal (ON_DEVICE / APP_TO_APP, LAN, CABLE, or SUB_SCREEN) reports NOT_READY, the SDK now sends one internal INIT before sending a payment. The original payment is sent once only after successful initialization and a fresh terminal-state confirmation. Already-ready terminals retain the direct payment path.
- Initialization failures return the Host error through the original payment callback. Preparation has a separate 60-second budget, including a state confirmation of at most 10 seconds. Expiry returns `212` with `Tapro initialization timed out`; a confirmed unavailable terminal after INIT returns `307` with `Terminal not ready after initialization`.
- Concurrent requests for the same terminal retain `305`. Disconnect, SDK reinitialization and session replacement clean up unsent preparation with `213`; late results cannot submit the old payment. Payment requests and INIT are not automatically replayed.
- Requires Tapro 1.0.6 for initialization and state confirmation. Submitted payment timeout behavior remains unchanged.

### 🐛 Fixed — Prompt USB disconnect notification

- Fixed VSP disconnect cleanup running after recovery had opened a replacement connection. Serial-port close failures now still release the USB connection; late reads, writes and probe timeouts are fenced to their original connection.
- VSP and RS232 now discard retired queued sends, handshake work and late USB-open results. Concurrent VSP faults finish resource retirement before notifying listeners. A physical detach during recovery completion wins over success, and terminal callbacks retain their commit order.
- AOA keeps the established USB identity through detach cleanup. Retired disconnect tasks and cancelled connection attempts no longer clear a replacement connection or callback.
- Confirmed physical detach of an established USB VSP, RS232 USB serial, AOA or Sub-Screen link now immediately sets `DISCONNECTED` and reports one `onDisconnected` with code `213`, skipping recovery and attach wait regardless of `autoReconnect`. Evidence is a matching USB detach broadcast or verified absence of the bound device. Ordinary communication errors, including USB read/write/probe failures without detach evidence, retain one silent recovery within the existing 10-second budget. Confirmed detach during recovery ends that attempt promptly. A later explicit `connect()` starts a fresh attempt; simply reattaching USB does not start a new SDK connection.
- Submitted payment callbacks, request identities and original deadlines are retained; the disconnect path does not replay a payment.
- Confirmed physical USB detach triggers no permission prompt or privileged authorization. Old cleanup and stale permission replies remain fenced; explicit `connect()` retains normal authorization behavior.

### 🐛 Fixed — LAN connection after failed recovery

- Fixed a same-address `connect()` hanging after Tapro restarts and the established connection recovery expires. Recovery failure now releases the stale reconnect state and delivers the single existing `onDisconnected` outcome with code `213` to queued connection listeners.
- LAN address discovery no longer starts a separate reconnect during established recovery; callbacks retained from a retired session are ignored. Submitted payment callbacks, request identities and original deadlines are preserved.
- A subsequent explicit connection attempt starts a fresh session, including normal first-connect error handling if the terminal is still unavailable.
- Fixed LAN ownership revocation (`TAKEN_OVER` by another client): the displaced session now stops silent recovery, background discovery, and auto-reconnect immediately, fails any unsent transaction with `213`, and delivers a single `onDisconnected(213)` with the `TAKEN_OVER` reason.
- Fixed reconnecting a disconnected or errored LAN terminal at the same host and port with an updated `ConnectionConfig` being rejected as a conflicting endpoint.

### 🐛 Fixed — Connection callback completion

- Synchronous reconnect completion or cancellation now retains its resulting state, preventing later connection calls from remaining queued after recovery has ended.

- Queued connection callers now receive the terminal disconnect when no reconnect remains.
  Callers waiting when established-link recovery takes ownership are transferred to that
  recovery's final outcome instead of remaining pending. Active retries retain their waiters.
- Disconnect delivery deduplicates shared listener instances and isolates listener exceptions
  so one failing listener cannot prevent delivery to other observers.
- Established-link recovery now always delivers its final disconnect once its recovery window
  elapses, even when the callback thread is busy or blocked. Previously a heavily loaded callback
  thread could leave recovery without ever reporting the final `onDisconnected(213)`.
- If a recovery attempt is cancelled for any reason other than your own explicit `disconnect()` /
  `removeConnectionListener()`, the SDK now still delivers exactly one final `onDisconnected(213)`
  instead of ending silently. An explicit caller-initiated detach continues to deliver no callback,
  as before.
- Back-to-back connection drops are now isolated from one another: a late outcome from an earlier
  recovery can no longer suppress or duplicate the callback for a newer connection attempt, so each
  attempt always reports its own single terminal result.
- A same-configuration `connect()` issued at the exact moment a recovery is concluding now joins
  that recovery and receives its single terminal result, and the originally connected listener still
  receives its own terminal callback. Previously, calling `connect()` with the same configuration in
  this brief window could cancel the concluding recovery and leave the original listener without any
  `onConnected` / `onDisconnected(213)` at all.
- New transaction requests continue to be rejected until a concluding recovery has fully finished
  releasing the previous connection, so a request can no longer be briefly admitted onto a link that
  is about to be torn down — even if the SDK's internal teardown step raises an error.

### 🔧 Improved — Request validation and build

- `AbortRequest` targets the original transaction through `originalTransactionRequestId`; it no longer needs a new `transactionRequestId`.
- Transaction request IDs longer than 32 characters are rejected locally (`302`) before transport.
- Published-API compatibility is covered by tests against a 1.1.0 consumer jar (Kotlin callable references, Java callers, binary and value checks). The library is compiled with `-Xjvm-default=all-compatibility`.

### 🔧 Improved — Paired Tapro 1.0.6 host behavior

The following changes apply when SDK `1.1.1` is paired with **Tapro 1.0.6**.

- **VOID & referenced REFUND error handling**: When a VOID targets a non-existent original transaction, Tapro returns error `C12` with the specific failure reason under the VOID request ID and skips printing a declined receipt. Non-QR VOID and referenced REFUND consistently fall back to the standard online flow and return the failure reason.
- **Post-sale tip & receipt payload**: Fixed total amount propagation in semi-integrated responses after post-sale tip adjustment. `receiptJson` `clerk` now returns the staff ID only (no longer concatenated with staff name).
- **A2A, USB, Sub-Screen & Cloud stability**:
  - Fixed A2A busy (`307`) lockups after abnormal transaction exit or paper-out result-page exit, and fixed A2A cold start failing when the standby screen had not been opened.
  - Fixed USB VSP re-plug probe lock residue and Sub-Screen player relaunch after warm-up initialization or backgrounding.
  - Fixed Cloud `signatureConfig` following `useHostConfig`, stopping Cloud `ABORT` retries after an explicit rejection response, and closing Cloud transactions after backing out of manual card entry.
- **Terminal info, offline & mode switching**: `GET_TERMINAL_INFO` runs in the background without disrupting in-flight transactions and falls back to cached terminal info when offline; online-only requests without network fail fast with `N07`. Switching between standalone and semi-integrated modes checks pending SAF queues atomically and prevents sign-in from overwriting the saved operating mode.
- **Deprecated action cleanup**: Removed the legacy `BALANCE_QUERY` transaction type in favor of `BALANCE_INQUIRY` (deserialization remains backward-compatible).

---

## v1.1.0

**Released 2026-10-20**

This release adds same-instance fluent field setters and makes LAN recovery and transaction
timeout behavior more predictable. No new dependency or error code is introduced.

### 💥 Changed — Field setters update the receiver

- All existing public field setters on configurations, requests, and common models now update
  their receiver and return that same object. Both ignored-return calls and fluent chains work.
  `ConnectionConfig`, `QueryRequest`, and request Builders already follow this convention.
- Existing constructor, getter, fluent setter, `copy`, and `componentN` JVM signatures remain.
  Converted model classes are no longer Kotlin data classes (`KClass.isData` is false); value
  equality, hash codes, string representations, and shallow `copy()` methods remain available.
- Use `copy()` explicitly before setters when you need to retain the original values. Do not
  mutate instances used as hash collection keys; serialize field updates before consumption.
- SDK initialization captures configuration values, including default staff/device metadata.
  Later setters do not update an initialized SDK. Submitted payment requests capture mutable
  payload fields before asynchronous processing. Runtime API signatures are unchanged.

### 🚀 New — Java-friendly TaplinkConfig timeout setter

- Added `TaplinkConfig.setTimeout(int)` so Java integrations can set the default transaction timeout
  in seconds without calling the full constructor. Like the other field setters, it returns
  the same `TaplinkConfig`; configure it before passing it to `TaplinkSDK.init()`.

### 🐛 Fixed — GET_TERMINAL_INFO error passthrough

- Removed Tapro-version-based conversion to synthetic error `352`. Tapro app versions are not SDK
  versions, and the former `1.0.9` threshold was not a verified minimum Tapro version. The SDK now
  preserves the actual error code and message returned by Tapro.

### 🐛 Fixed — LAN reconnect completion after endpoint changes

- With automatic reconnect enabled, an unsuccessful LAN handshake stays within the recovery
  attempt instead of reporting an error/disconnect before trying the same terminal's newly
  discovered port. Successful recovery notifies the original connect caller and observers;
  exhausted or rejected recovery reports one final error per observer and releases queued callers.
  Cancelled socket callbacks cannot overwrite a replacement connection. Direct failure reporting
  with automatic reconnect disabled and the existing transaction fast-recovery path are preserved.
- LAN service discovery no longer exits silently when a stale `CONNECTING` status remains after a
  direct WebSocket timeout; exhausted discovery now reaches the connection error callback.
- Address-change reconnects wait briefly for the cancelled connection operation to release its
  lock, clear reconnect state when the replacement attempt fails, and notify listeners that were
  queued during the attempt instead of leaving them pending indefinitely.
- Duplicate `onReconnecting` callbacks are suppressed when the explicit listener and the retained
  reconnect listener refer to the same object.

### 🔧 Improved — Explicit LAN reconnect policy and request timeouts

- `ConnectionConfig.autoReconnect = false` now keeps a failed direct LAN connection from falling
  back to mDNS discovery, and does not start LAN monitoring or reconnect after passive disconnects,
  peer restarts, or mDNS address changes. Explicit `discoverLanServices()` and
  `autoDiscoverAndConnect()` behavior is unchanged.
- With automatic reconnect enabled, a failed direct LAN endpoint can now follow the same host to a
  newly advertised port. The previous endpoint is preserved for address-change comparison, so the
  discovered service triggers reconnection instead of being rejected or treated as unchanged.
  Discovery also completes as soon as the matching resolved service appears instead of always
  waiting for the full 30-second discovery window. All automatic and explicit mDNS discovery is
  limited to non-connected states; a successful LAN connection stops discovery immediately.
- `PaymentRequest.requestTimeout` uses milliseconds for compatibility with existing SDK releases.
  It takes precedence over `TaplinkConfig.timeout`, which remains in seconds and defaults to 180.
  When the request value is absent, the SDK converts the global value to milliseconds; the same
  effective millisecond value is used in signed `bizData` and the local callback timer.
- APP-to-APP requests ignore callback timeout and do not return `306`; their callback remains active
  for the normal response. LAN/Cable callbacks receive `306` once at timeout. Tapro cancels and
  exits only cancellable LAN/Cable transactions; non-cancellable flows finish locally without
  sending a late callback result. Integrations must query before deciding whether to retry.
- Semi-integrated card-reading timeout is returned as a terminal `FAILED` transaction result with
  the message `read card timeout`, not as a communication-level callback failure.

### 💥 Changed — SDK-managed one-shot recovery for established connections

- A connection that was already established and then drops abnormally now always gets exactly ONE
  silent, SDK-internal recovery attempt (same protocol, same terminal) before any final result is
  reported. This applies to every connection mode (LAN, Cable VSP/RS232/AOA host, local AIDL, and
  SUB_SCREEN) and happens regardless of `autoReconnect` — including when it is disabled. First-connect
  (never-established) failures keep their existing behavior.
- During the attempt the SDK is fully silent to callers: no `onReconnecting`, no `onError`, and no
  transient `onDisconnected`. The registered `ConnectionListener` is not removed by the SDK.
- `onError` is now scoped to an explicit `connect()` call only. A fault on an already-established
  connection is never surfaced via `onError`.
- Each observer receives exactly one terminal callback: `onConnected` on successful recovery, or a
  single `onDisconnected` with error code `213` on failure. On failure, in-flight transaction
  callbacks are cleared once via the existing physical-disconnect cleanup, alongside that single
  `onDisconnected(213)`; there is no early synthetic `306`.
- Recovery never resubmits or replays a payment. On success the original `PaymentCallback` and its
  `traceId`/`transactionRequestId` correlation are retained and the rebuilt receive route is
  reattached to the same mapping. A request submitted while recovery is in progress is rejected with
  error code `213` before send (not queued, not replayed); existing requests keep their own timeout.
- The single attempt is bounded by a 5000 ms budget and validates the original terminal identity;
  if the terminal identity cannot be reliably confirmed, the attempt ends in disconnect rather than
  attaching to a different terminal. Recovery is non-interactive: it never triggers a USB permission
  request, privileged grant, or pairing/authorization UI. Error codes `307`/`308`, the `306`
  query-first guidance, and all transaction result semantics are unchanged.

### 🧭 Migration from v1.0.10

- Set `PaymentRequest.requestTimeout` in **milliseconds** (for example, `30_000L` for 30 seconds).
  `TaplinkConfig.timeout` remains in **seconds**; the default is 180 seconds. A positive request
  value takes precedence over the global value.
- Java callers can set the global timeout without using the full `TaplinkConfig` constructor.
  `setTimeout(int)` updates its receiver; retaining the return value is optional. Complete
  configuration before initialization; later changes require explicit reinitialization:

  ```java
  TaplinkConfig config = TaplinkConfig.create(appId, secretKey);
  config.setTimeout(180).setLogEnabled(false);
  TaplinkSDK.initSDK(context, config);
  ```

- If the app handles `getTerminalInfo()` errors, inspect the actual code and message returned by
  Tapro. Do not rely on the SDK to translate an unsupported-action response into `352`.
- For a LAN connection that must not recover automatically, use
  `ConnectionConfig.setAutoReconnect(false)`. Explicit discovery APIs remain available.
- After LAN/Cable callback error `306`, query the original transaction ID before deciding on a
  retry. Treat a card-reading `FAILED` result as a transaction outcome, not `onFailure`.

**Compatibility:** Existing v1.0.10 public request signatures remain available. Review timeout
values and error handling when upgrading. Callers that relied on setters creating copies must
use `original.copy().setTimeout(...)` (Kotlin) or explicitly construct an independent object
before mutation (Java). Kotlin reflection consumers must account for `isData = false`.

---

## v1.0.10

**Released 2026-09-15**

This release makes connection selection deterministic, removes the SDK's runtime JSON-library
dependency, and hardens connection recovery across LAN, Cable, and repeated SDK initialization.

### 💥 Breaking Changes

- **Automatic transport selection has been removed.** `CrossDeviceStrategy.AUTO`,
  `CableProtocol.AUTO`, `ConnectionConfig.setAutoPriority(...)`, and the `autoPriority` argument of
  `createCrossDeviceMode(...)` are no longer available.
- `ConnectionConfig.createCrossDeviceMode(...)` now requires an explicit `LAN` or `CABLE`
  strategy. A `CABLE` strategy also requires one concrete protocol: `USB_VSP`, `RS232`, or
  `USB_AOA`.
- Calling `setConnectionMode(ConnectionMode.CROSS_DEVICE)` without first calling
  `setCrossDeviceStrategy(...)` now throws `IllegalArgumentException` instead of silently choosing
  a transport.

### 🔧 Improved

- Re-initializing the SDK now tears down the previous connection, listeners, and pending payment
  callbacks before creating new managers, preventing stale connections and duplicate callbacks.
- A stale `CONNECTING` / `WAIT_CONNECTING` state is reset when the underlying transport is no
  longer active, so a subsequent `connect()` can start normally instead of waiting forever.
- `getTerminalInfo()` could infer unsupported-action errors from a Tapro-version threshold and
  rewrite them as synthetic error `352`. This inference is removed in v1.1.0 because the threshold
  was not verified and could misclassify real errors.
- Device identity is now attributed from the active transport, avoiding stale or cross-transport
  device IDs after reconnects.

### 🐛 Fixed

- Fixed `NoClassDefFoundError: java.lang.BootstrapMethodError` during `TaplinkSDK.init()` on
  Android API 24 and 25.
- Existing Jackson-era connection caches remain readable, and response parsing accepts both the
  legacy object-valued `bizData` representation and the newer string-valued representation.
- LAN recovery now follows the WebSocket's actual endpoint when the same Tapro terminal
  re-advertises on a different host or port. A failed immediate reconnect can fall back to the
  configured delayed retry policy instead of remaining stuck.
- Same-endpoint mDNS replacement after a service-loss event now invalidates a half-open socket,
  while timestamp-only re-registration of a healthy service leaves the connection intact.
- Android NSD `FAILURE_ALREADY_ACTIVE` now uses a bounded, backoff resolve retry; pending retries
  are cancelled when the service is lost or monitoring stops.
- Disconnect notifications and VSP reconnect-after-unplug handling no longer leave the SDK in an
  inconsistent connection state.

### 📦 Dependencies

- Removed `jackson-databind` and `jackson-module-kotlin` from the SDK and published POM.
- The protocol implementation now uses Android's built-in `org.json` classes and adds no
  replacement runtime JSON dependency. Integrator applications may continue using their own
  Jackson or Gson version independently.

### 🧭 Migration from v1.0.9

Update the dependency version:

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.10")
}
```

Choose the Cross-Device channel and, for Cable, the protocol explicitly:

```kotlin
// v1.0.9 — removed in v1.0.10
ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.AUTO, host, port)
ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.CABLE) // cable AUTO

// v1.0.10
ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.LAN, host, port)
ConnectionConfig.createCrossDeviceMode(
    CrossDeviceStrategy.CABLE,
    cableProtocol = CableProtocol.USB_VSP
)
```

- If an application previously relied on runtime LAN/Cable failover, move that policy to the
  application layer and switch only when no transaction is in flight.
- Typed TapLink transaction integrations otherwise require no source changes.
- `BasicResponseJacksonSerializer` and `BasicResponseJacksonDeserializer` were internal protocol
  helpers despite their public JVM visibility and have been removed. Integrations must not import
  SDK implementation helpers.

---

## v1.0.9

**Released 2026-09-03**

This release reorganizes how a connection is described. Integration is now expressed as a **business form** — where the business app and Tapro physically live relative to each other — instead of as a **transport** (App-to-App / LAN / Cable). The new API supports automatic or explicit Cross-Device channel selection.

### 💥 Connection model: what changed since v1.0.8

**Before (v1.0.8 and earlier)** — you picked the transport directly:

```kotlin
ConnectionConfig().setConnectionMode(ConnectionMode.APP_TO_APP)          // same device
ConnectionConfig().setConnectionMode(ConnectionMode.LAN).setHost(...)    // over the network
ConnectionConfig()
    .setConnectionMode(ConnectionMode.CABLE)
    .setCableProtocol(CableProtocol.USB_VSP)                              // over a cable
```

**Now (v1.0.9)** — you pick the integration form, and the transport is a property of it:

```kotlin
// Same terminal: business app and Tapro on one device
ConnectionConfig.createOnDeviceMode()

// Separate terminal (Tapro as a standalone PIN Pad), reached over LAN
ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.LAN, host = "192.168.1.20", port = 8443)

// Separate terminal, reached over a cable
ConnectionConfig.createCrossDeviceMode(
    CrossDeviceStrategy.CABLE,
    cableProtocol = CableProtocol.USB_VSP
)
```

| | v1.0.8 model | v1.0.9 model |
|---|---|---|
| Selection unit | Transport (`ConnectionMode`) | Integration form (`ConnectionMode`) + channel (`CrossDeviceStrategy`) |
| Same-device | `APP_TO_APP` | `ON_DEVICE` (normalizes onto App-to-App internally) |
| Separate device | `LAN` **or** `CABLE`, chosen at build time | `CROSS_DEVICE` + `AUTO` / `LAN` / `CABLE` |
| Cable protocol | `CableProtocol` selection | `AUTO` by default, or explicit `USB_VSP`, `RS232`, or `USB_AOA` |
| Sub-screen | `SUB_SCREEN` | unchanged |

**Scope of the change**

- **Cross-Device configuration.** `CrossDeviceStrategy.AUTO` selects between LAN and Cable at runtime; `LAN` and `CABLE` select a channel explicitly. Cable uses `CableProtocol.AUTO` by default or accepts a concrete protocol. Automatic selection is removed in v1.0.10; see that release's migration guide.
- **`CrossDeviceStrategy` has no `CLOUD` value on purpose.** Cloud-dispatched orders are delivered to Tapro by the cloud backend; the SDK never establishes or drives a Cloud connection. A `Cross-Device / Cloud` badge shown on Tapro is a Tapro-side display concern only.

### 🚀 New Features

- **Integration modes decoupled from transport.** `ConnectionMode` gains two business-level values:
  - **`ON_DEVICE`** — the business app and Tapro run on the same terminal (currently implemented via App-to-App). Normalizes internally onto `APP_TO_APP`.
  - **`CROSS_DEVICE`** — Tapro acts as a standalone PIN Pad reached over a connection channel. The channel is chosen via the new **`CrossDeviceStrategy`** config (`AUTO`, `LAN`, or `CABLE`), not by a separate top-level mode.

  ```kotlin
  // On-device (same terminal)
  val onDevice = ConnectionConfig.createOnDeviceMode()

  // Cross-Device over LAN
  val lan = ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.LAN, host = "192.168.1.20", port = 8443)

  // Cross-Device over cable; select the concrete transport explicitly.
  val cable = ConnectionConfig.createCrossDeviceMode(
      CrossDeviceStrategy.CABLE,
      cableProtocol = CableProtocol.USB_VSP
  )
  ```

- **`CrossDeviceStrategy { AUTO, LAN, CABLE }`** — new config enum selecting the CROSS_DEVICE connection strategy. Set via `ConnectionConfig.setCrossDeviceStrategy(...)`; `AUTO` tries LAN and Cable according to the configured priority.
- **Cable protocol selection.** `CrossDeviceStrategy.CABLE` uses `CableProtocol.AUTO` by default, or accepts `USB_VSP`, `RS232`, or `USB_AOA` explicitly.

- **`CrossDeviceStrategy` intentionally has no `CLOUD` value.** Cloud-dispatched orders are delivered to Tapro directly by the cloud backend; the SDK never establishes, authenticates, or drives a Cloud connection. Tapro may still display a `Cross-Device / Cloud` badge based on service-plan/sign-in permissions, but that is a Tapro-side display concern only — it is not selectable or resolvable through this SDK.

- **`getTerminalInfo()` — read-only terminal info query.** The `GET_TERMINAL_INFO` control action lets integrators fetch the merchant and terminal information for **the single, currently connected Tapro device** — not a cloud merchant lookup, and not a terminal-list query (no pagination, no `terminals[]`, no `nextToken`).

  ```kotlin
  TaplinkSDK.getTerminalInfo(object : TerminalInfoCallback {
      override fun onSuccess(info: TerminalInfo) {
          // info.merchantId, info.dbaName, info.midList, info.terminal.sn, info.terminal.model, ...
      }

      override fun onFailure(error: PaymentError) {
          // In v1.1.0, the SDK preserves Tapro's actual error code and message.
      }
  })
  ```

  - Public API surface: `TaplinkApi.getTerminalInfo(callback)`, `TaplinkSDK.getTerminalInfo(callback)` (static + instance), `TaplinkClient.getTerminalInfo(callback)`.
  - New independent callback `TerminalInfoCallback` (`onSuccess(TerminalInfo)` / `onFailure(PaymentError)`) — **not** `PaymentCallback`. `GET_TERMINAL_INFO` is a read-only control action, not a transaction: it does not create a transaction, does not require a `transactionRequestId`, and its result must never be interpreted with payment-progress/success semantics.
  - New public models: `TerminalInfo`, `MerchantMid`, `Terminal`, `TerminalTid`. Top-level merchant fields (`merchantId`, `dbaName`, `mcc`, `country`, `stateName`, `cityName`, `street`, `detailAddress`, `zipCode`, `midList`) mirror the public "Retrieve merchant" API contract; `terminal` is nested (mirroring a single element of the "List merchant terminals" contract: `sn`, `vendor`, `model`, `tidList`). Merchant branding metadata is intentionally excluded from the SDK response because this read-only query is limited to merchant/terminal identity metadata. Never returns `secretKey`, `appId`, network addresses, card data, or transaction details. Merchant `status` and `createTime` (merchant and terminal level) are intentionally **not** part of the response — Tapro has no real, backend-provisioned source for them today, so they are omitted rather than fabricated or returned as `null` placeholders.
  - `GET_TERMINAL_INFO` responds even while Tapro is processing a payment transaction, and is not affected by transactional API-permission / service-plan gating — though it still goes through the same request signature verification as every other action.
  - Historical 1.0.9 behavior converted selected errors to synthetic `352` based on a Tapro-version threshold. This could misclassify genuine errors; v1.1.0 removes the heuristic and preserves the error code/message received from Tapro.

- **`SUB_SCREEN` connection mode (recommended for cross-device secondary display)** — A dedicated connection mode that combines USB Virtual Serial Port (VSP) transport with mandatory sub-screen activation. Use `ConnectionConfig.createSubScreenMode()` or `ConnectionConfig().setConnectionMode(ConnectionMode.SUB_SCREEN)` to connect.

  This mode **treats screen player failure as a connection failure**: `onConnected` is only delivered when both the VSP link AND the USB customer-facing display are confirmed ready. If the screen player cannot be opened, `onError` is delivered with the new error code **351** and the connection is torn down.

  ```kotlin
  // Recommended: one-step connection for cross-device sub-screen
  val config = ConnectionConfig.createSubScreenMode()

  TaplinkSDK.connect(config, object : ConnectionListener {
      override fun onConnected(deviceId: String, taproVersion: String) {
          // Both VSP transport AND the sub-screen are ready.
          // Full transaction API is available (sale, refund, void, etc.).
      }

      override fun onDisconnected(reason: String) { /* ... */ }

      override fun onError(error: ConnectionError) {
          if (error.code == "351") {
              // VSP connected, but the sub-screen failed to open.
              // Check: Tapro v1.0.5+ running? USB display connected?
          }
      }
  })
  ```

- **Error code 351 — Sub_Screen Open Failed** — Returned in `ConnectionListener.onError` when using `SUB_SCREEN` mode and the remote Tapro fails to open the USB screen player within the timeout window.

  For a complete guide on integrating the secondary display — including display detection, Compose rendering inside `Presentation`, lifecycle management, and common use cases (ad carousel, order list, tip selection) — see **[SUB_SCREEN_INTEGRATION.md](./SUB_SCREEN_INTEGRATION.md)**.

### 🔧 Improved

- **Connection retry behavior.** Requesting a *different* configuration while a previous attempt is still in `CONNECTING` now cancels the stale attempt and starts fresh, instead of silently queueing behind it.
- **Cable connection reliability.** USB cable kernels (VSP / RS232-Serial / AOA) now fail fast when **no USB device is attached**, avoiding phantom on-board UART polling. AOA control-transfer timeouts were raised (100 ms → 1000 ms) with added diagnostics so the accessory hand-off no longer silently fails.
- **Fail-fast on an unresponsive cable link.** Before every transaction/query the SDK now runs a lightweight liveness probe on the active transport (for VSP cable, a handshake round-trip). If the peer (Tapro) has stopped responding — e.g. its UART receive loop is stuck with a *"port timeout"* after a prior transaction — the call now returns error **`213` (connection disconnected)** within ~3 s instead of hanging until the full transaction timeout. The dead link is torn down so the next call can reconnect. Integrators should treat `213` like other connection errors (reconnect and retry).

### 🐛 Fixed

- **LAN connection no longer drops (~every 5s) on mDNS re-registration.** Tapro re-advertises its mDNS service with a fresh timestamp in the instance name (`Taplink-Server-<timestamp>-<serial>`) without actually restarting. The client mis-classified the new instance name at the same host:port as a "peer restart" and force-closed the healthy WebSocket (surfacing as a `1000` normal closure loop). Peer-restart detection now compares the parsed **serial**, so a same-serial re-registration (timestamp-only change) keeps the live socket instead of tearing it down.
- **`CrossDeviceStrategy.LAN` no longer attempts a USB/cable connection.** When a Cross-Device session explicitly selected the LAN strategy but the configuration also carried a `cableProtocol` value (common when callers pass a non-null protocol regardless of the chosen strategy), protocol resolution matched the cable branch before the LAN branch and connected over USB AOA instead of the configured host — triggering a USB permission prompt and failing with error **`212`**, while the configured `host`/`port` were never used. LAN now takes precedence during protocol resolution, `CrossDeviceStrategy.LAN` clears any residual cable protocol, and a LAN session can no longer fall back to the cable try-order.
- **LAN connection no longer hangs forever after Tapro restarts.** When the Tapro terminal restarted (or its WebSocket server was recreated) without a graceful close, the client socket was left *half-open*: the local endpoint still reported `ESTABLISHED`, so no close callback ever arrived and the SDK kept reporting `CONNECTED` while every request silently disappeared with no error, no timeout and no reconnect. Three defects combined to produce this:
  - The LAN client did not enable WebSocket protocol-level ping/pong (RFC 6455), so a vanished peer was never detected. Keepalive is now enabled with a 60-second timeout. This is transport-level liveness detection only — no business message is exchanged and Tapro answers pings automatically in the WebSocket layer — so it does not reintroduce an application heartbeat.
  - Tapro re-registers its mDNS service under a **new instance name at the same `host:port`** when it restarts. That is neither an address change (the endpoint is identical) nor a socket event, so it was ignored entirely. The SDK now recognises this pattern as a peer restart and invalidates the stale link so the existing reconnect path can run.
  - Every LAN close was reported upward as a generic `E213`, discarding the real WebSocket close code. Close code `1006` (abnormal closure) was consequently classified as a permanent connection error that skipped reconnect, so a routine network drop left the SDK stuck until a manual reconnect. The real close code is now propagated and `1006` is treated as a recoverable disconnect that triggers reconnect.
- **mDNS discovery no longer floods with `Resolve failed ... error: 3`.** Every Tapro terminal advertising on the subnet was resolved concurrently, but Android's `NsdManager` permits only one in-flight `resolveService()` call and rejects the rest with `FAILURE_ALREADY_ACTIVE` (error 3) — including the resolve for the terminal actually being connected to. Discovery now resolves only the bound terminal and serialises resolve requests, with a watchdog that releases the resolve slot if `NsdManager` never invokes either callback.
- **`openUsbScreenPlayer()` no longer fails with `T06`.** The internally generated `transactionRequestId` was built from the action name plus a millisecond timestamp (`OPEN_USB_SCREEN_PLAYER_<13 digits>` = 36 characters), exceeding the terminal's 32-character limit. It now uses a short `USP_<timestamp>` prefix (17 characters). Integrators could not work around this because the API takes no request-id parameter.
- **Cable / `USB_VSP` reconnect no longer times out.** The VSP client waited passively for Tapro to send the application-layer handshake request. Tapro only sends that request during its own connect flow, so when the cable was never physically unplugged — Tapro still reporting the USB link as connected — a reconnect initiated by the POS app alone never received a handshake and `onConnected` was never delivered, leaving the app unable to send further requests. The VSP client now actively sends `##TAPLINK_HSK_REQ##` every second until the peer answers, matching the behaviour already used by the `RS232` and `USB_AOA` transports. No API change is required; `connect()` after a `disconnect()` now succeeds on an already-open cable.
- **Cable / `USB_VSP` "cannot connect" right after plugging in the cable.** The VSP client looked for the USB CDC-ACM serial device exactly once at `connect()` time and failed immediately if it was not found. When `connect()` was called right after the cable was plugged in — before the CDC-ACM interface finished enumerating — the attempt failed with "No VSP device found" even though the cable was physically connected. The VSP client now waits up to 6 seconds (polling every 500 ms, fully cancellable) for the VSP device to appear before giving up, matching the plug-and-play behaviour of the `RS232` transport. No API change is required.

### 🧭 Migration

Update the dependency version:

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.9")
}
```

The v1.0.9 API allows `AUTO`, `LAN`, or `CABLE`. New code targeting v1.0.10 must select `LAN` or `CABLE` explicitly and provide a concrete Cable protocol; see the v1.0.10 migration guide above.

| v1.0.8 API (still supported) | v1.0.9 API (recommended) |
|---|---|
| `ConnectionMode.APP_TO_APP` / `createAppMode()` | `ConnectionMode.ON_DEVICE` / `createOnDeviceMode()` |
| `ConnectionMode.LAN` / `createLanMode(host, port)` | `createCrossDeviceMode(CrossDeviceStrategy.LAN, host, port)` |
| `ConnectionMode.CABLE` / `createCableMode(protocol)` | `createCrossDeviceMode(CrossDeviceStrategy.CABLE, cableProtocol = protocol)` |
| `ConnectionMode.SUB_SCREEN` / `createSubScreenMode()` | *unchanged* |

**Reconnect timing:** wait until `TaplinkSDK.getConnectionStatus()` reports `DISCONNECTED` before calling `connect()` again — `disconnect()` returns before the underlying serial handle is fully released.

---

## v1.0.8

**Released 2026-08-07**

Adds LAN terminal discovery (mDNS and QR code scan), per-transaction signature and tip configuration with an explicit configuration source, more granular transaction progress events, and convenient `ConnectionConfig` factory methods. JSON serialisation moves from Gson to Jackson.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.8")
}
```

### 🚀 New Features

- **LAN service discovery** — `TaplinkSDK.discoverLanServices(DiscoveryListener)` runs a one-shot mDNS (`_taplink._tcp`) discovery and returns the resolved `host`/`port` list **without connecting**. Discovery times out after 15 seconds.
- **LAN QR code scan** — `TaplinkSDK.scanLanQrCode(DiscoveryListener)` opens the SDK's built-in full-screen camera scanner, reads a `lan://host/port` QR code shown by Tapro, and returns the address **without connecting**.
- **One-call connection variants** — `TaplinkSDK.autoDiscoverAndConnect(ConnectionListener)` and `TaplinkSDK.scanAndConnect(ConnectionListener)` discover/scan and connect in a single step.
- **`DiscoveredService`** model and **`DiscoveryListener`** callback for the new discovery APIs.
- **Discovery/scan error codes** `E501`–`E506` (no services found, all failed, already in progress, user cancel, permission denied, no camera).
- **Signature routing** — `signatureConfig` on `SaleRequest`, `AuthRequest` and `RefundRequest.nonReferencedBuilder()` controls per-transaction signature capture. `SignatureConfig.useHostConfig` (default `true`) selects the configuration source **as a whole**: `true` uses the terminal's signature settings and ignores `entryLocation`/`threshold`; `false` uses the request configuration only and never reads the terminal settings. With `useHostConfig = false`, `entryLocation` is mandatory — `ON_SCREEN` forces the e-signature page, `ON_RECEIPT` skips the screen and prints a signature line, and `NONE` explicitly disables signature capture. Optional `threshold` (smallest currency unit) captures a signature only when the final amount is **greater than** the threshold. For compatibility with the previous `signatureEntryLocation` field, providing an `entryLocation` is by itself enough to select the request configuration — `SignatureConfig(entryLocation = ON_SCREEN)` overrides the terminal settings instead of being ignored because `useHostConfig` defaults to `true` (see `SignatureConfig.resolvedUseHostConfig`).
- **Signature on non-referenced refunds** — `RefundRequest.nonReferencedBuilder().setSignatureConfig(...)` applies the same signature rules to a non-referenced refund, where the cardholder presents a card and can be asked to sign. A **referenced** refund reuses the original transaction's card data and rejects `signatureConfig` with `IllegalArgumentException` (raw JSON / Cloud requests are rejected with `E302`).
- **Request-driven receipt tip area** — when the request tip configuration applies (`useHostConfig = false`), it replaces the terminal's receipt tip settings **as a whole** and the two are never combined. The tip is captured in exactly one place: with `onScreenTip = true` the amount is settled on the tip screen and the receipt carries no tip area at all, while `onScreenTip = false` moves capture to the receipt — the terminal prints the suggested tip amounts when `suggestions` is provided, or a blank tip line when it is not, so the cardholder can write the tip by hand. The terminal's own blank tip line is never added on top. The resulting tip area is also written into the `receiptJson` returned with the transaction result, so it is available whether the terminal prints the receipt or your app does.
- **Tip configuration source** — `TipConfig.useHostConfig` (default `false`) selects the tip configuration source as a whole: `false` uses the request fields as-is, and any field left out is treated as "not specified by the request" rather than falling back to the terminal value — this now applies to `tipMode` and `tipWithTax` as well as to `suggestions`. `true` uses the terminal's tip configuration and ignores `onScreenTip`/`tipMode`/`tipWithTax`/`suggestions`; it is evaluated **before** `onScreenTip`, so `useHostConfig = true` combined with `onScreenTip = false` does not skip tipping. When `true` and the terminal has no tip configuration, the transaction is **not** blocked — the tip flow is simply skipped. Note that `tipMode` and `tipWithTax` are non-null with defaults in the typed SDK, so only raw-JSON and Cloud requests can actually omit them.
- **More `PaymentEvent` progress states** — `PaymentCallback.onProgress(event)` can now report additional stages of the transaction, including `OnlineProcessing`, `EmvProcessing`, `RemoveCard`, `CardRemoved`, `SignatureCompleted`, `PrintCompleted` and `PrintFailed`. Event codes the SDK does not recognize are delivered as a generic fallback event instead of being dropped, so a newer terminal never breaks an older SDK. Treat `PaymentEvent` as an **open set**: match only the states you care about and always keep an `else` branch.
- **`AppToAppMode`** enum with `ConnectionConfig.setAppToAppMode(mode)` and `ConnectionConfig.createAppMode(mode)` for selecting the App-to-App behaviour per connection.
- **`TipSuggestions.names`** — optional display labels matched positionally to `values`; set through the constructor or `setNames(...)`. When `names` is missing or its size differs from `values`, the labels are ignored and the values are still used.
- **`PaymentResult.relatedTransactionStatus` and `PaymentResult.transactionBatchStatus`** — expose the status of the related transaction and of the batch the transaction belongs to.
- **`PrintReceipt.TOTAL` and `PrintReceipt.DETAIL`** enum constants for batch report printing.
- **`ConnectionConfig` factory methods** — `createAppMode()`, `createCableMode()`, `createLanMode(host, port)`, `createLanMode()` (cached), and `createDefault()` for concise connection setup.

### 💥 Breaking Changes

- **JSON serialisation moved from Gson to Jackson.** The published POM now declares `com.fasterxml.jackson.core:jackson-databind:2.17.2` and `com.fasterxml.jackson.module:jackson-module-kotlin:2.17.2` instead of `com.google.code.gson:gson:2.13.1`. Both are `implementation` dependencies of the SDK, so **integrations that only use the typed request/response models need no change** — the switch is not visible through `TaplinkClient`, `SaleRequest`, `PaymentResult`, and so on.
- **`BasicRequest.bizData` and `BasicResponse.bizData` changed type** from `com.google.gson.JsonObject` to `String` (the raw JSON payload). This only affects integrations that build or read the low-level protocol envelope directly. Parse the string with your own JSON library, or move to the typed request/response models.
- **`BasicResponseTypeAdapter` (Gson) was removed** and replaced by `BasicResponseJacksonSerializer` / `BasicResponseJacksonDeserializer`. These are internal serialisation helpers — remove any manual Gson `registerTypeAdapter` wiring for `BasicResponse`.
- **`PaymentEvent.WaitingOnlineResponse` was removed.** Use `PaymentEvent.OnlineProcessing` instead, which reports the same stage. Because `PaymentEvent` gained further states in this release, an exhaustive `when` over it will no longer compile — add an `else` branch.
- **`TipConfig` and `TipSuggestions` constructors gained parameters** (`useHostConfig` and `names` respectively). Named arguments and the `setXxx()` chaining API are unaffected; only positional construction needs updating.
- **`ConnectionConfig.createAppMode()` now takes an optional `AppToAppMode`.** Kotlin callers are unaffected thanks to the default value; Java callers using the no-argument form must pass `AppToAppMode.CUSTOM` explicitly.

### 📦 Dependencies

- **Jackson replaces Gson** — `jackson-databind` and `jackson-module-kotlin` **2.17.2**. If you previously added Gson manually to work around missing SDK classes, that workaround is no longer needed. Applications that use Gson for their own code are unaffected — the SDK no longer pulls it in transitively.
- QR scanner is built on **CameraX 1.3.4** and **ZXing 3.5.3**. These are `implementation` dependencies inside the SDK and are **not** exposed transitively. Host apps that use `scanLanQrCode` or `scanAndConnect` must add them explicitly:

```kotlin
dependencies {
    // Required only if you use the QR scan APIs
    val cameraxVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
    implementation("com.google.zxing:core:3.5.3")
}
```

- mDNS discovery (`discoverLanServices` / `autoDiscoverAndConnect`) uses Android's built-in NSD — **no extra dependency required**.

### 🔧 Improvements

- `CAMERA` permission and scanner Activity are pre-declared in the SDK manifest — no manifest changes needed in your app.
- Scanner selects back camera → front camera → first available camera; reports `E506` if none is usable.
- `BatchCloseRequest.printReceipt` now supports batch-report-specific values: `TOTAL` (total report only) and `DETAIL` (detail report only) alongside the existing `AUTO`, `BOTH`, and `NONE`.
- `BatchCloseRequest` no longer rejects the transaction-receipt values `MERCHANT` and `CUSTOMER`. They describe receipt copies and are meaningless for a batch report, so the SDK normalizes them (together with `AUTO` and `null`) to `AUTO` through the new `BatchCloseRequest.resolvedPrintReceipt` property. The terminal therefore falls back to its own batch report configuration instead of receiving a validation error.

### 🧭 Migration from v1.0.7

For integrations built on the typed request/response models (`TaplinkClient`, `SaleRequest`, `PaymentResult`, …), v1.0.8 is a drop-in upgrade — the Gson-to-Jackson switch is invisible at that level. Check the [Breaking Changes](#-breaking-changes) above if you touch `BasicRequest`/`BasicResponse` directly or exhaustively match on `PaymentEvent`. Beyond that, these details are worth checking:

- **`TipConfig` no longer falls back to the terminal configuration field by field.** With the default `useHostConfig = false`, `suggestions = null` means "no suggestions" instead of "use the terminal's suggested values". Pass `TipConfig(useHostConfig = true)` to keep letting the terminal own the tip experience, or provide `suggestions` explicitly.
- **Batch Close no longer fails on `MERCHANT` / `CUSTOMER`.** If your integration relied on receiving a validation error for those values, note that a batch close is now accepted and printed according to the terminal's batch report configuration.
- **`TipConfig` gained `useHostConfig` as its first constructor parameter.** Named arguments and the `setXxx()` chaining API are unaffected; only positional construction such as `TipConfig(true, TipMode.ON_SALE)` needs updating.

**Signature entry location (raw JSON / Cloud integrations)**

Integrations that send the legacy `signatureEntryLocation` field — the Cloud API and raw-JSON semi-integrations — keep working unchanged: Tapro maps it to a request-side `signatureConfig` with the same override semantics as before. `signatureConfig` takes precedence when both are present.

```jsonc
// Still supported — behaves exactly as in v1.0.7
{ "signatureEntryLocation": "ON_RECEIPT" }

// Equivalent v1.0.8 form
{ "signatureConfig": { "useHostConfig": false, "entryLocation": "ON_RECEIPT" } }

// Also equivalent — an explicit entryLocation implies the request configuration
{ "signatureConfig": { "entryLocation": "ON_RECEIPT" } }
```

**LAN Discovery (optional)**

Replace manual IP/port input with automatic discovery:

```kotlin
// Before (v1.0.7) — user must type IP and port manually
val config = ConnectionConfig()
    .setConnectionMode(ConnectionMode.LAN)
    .setHost("192.168.1.100")
    .setPort(8443)
TaplinkSDK.connect(config, listener)

// After (v1.0.8) — auto-discover and connect
TaplinkSDK.autoDiscoverAndConnect(listener)

// Or: discover first, then connect manually
TaplinkSDK.discoverLanServices(object : DiscoveryListener {
    override fun onDiscovered(services: List<DiscoveredService>) {
        val target = services.firstOrNull() ?: return
        val config = ConnectionConfig.createLanMode(target.host, target.port)
        TaplinkSDK.connect(config, listener)
    }
    override fun onError(error: ConnectionError) { showError(error.message) }
})
```

**Signature Routing (optional)**

Add per-transaction signature control to Sale or Auth. Omitting `signatureConfig` keeps the v1.0.7 behavior (the terminal's own signature settings apply):

```kotlin
// Use the terminal (host) signature configuration — same as omitting the object
val request = SaleRequest.builder()
    .setReferenceOrderId("ORDER_001")
    .setTransactionRequestId("TXN_${System.currentTimeMillis()}")
    .setAmount(AmountInfo.of(1000L, "USD"))
    .setSignatureConfig(SignatureConfig.useHostConfig())  // new in v1.0.8
    .build()

// Use the request configuration only
.setSignatureConfig(SignatureConfig.onScreen())                          // always sign on screen
.setSignatureConfig(SignatureConfig.onScreenAbove(BigDecimal("2500")))   // sign above $25.00
.setSignatureConfig(SignatureConfig.onReceipt())                         // print a signature line
.setSignatureConfig(SignatureConfig.none())                              // explicitly no signature
```

**Tip Configuration Source (optional)**

`TipConfig` gains `useHostConfig`. The default (`false`) keeps the v1.0.7 request-driven behavior, except that `suggestions` is no longer implicitly filled in from the terminal — pass it explicitly when you need suggested values:

```kotlin
// Let the terminal own the whole tip experience
TipConfig(useHostConfig = true)

// Drive the tip experience entirely from the request
TipConfig(
    useHostConfig = false,
    onScreenTip = true,
    tipMode = TipMode.ON_SALE,
    suggestions = TipSuggestions(FeeMode.RATE, listOf(15, 18, 20))
)
```

See also the [API Reference](API-REFERENCE.md) and the [LAN Address Acquisition guide](README.md#lan-address-acquisition-discovery--qr-scan).

---

## v1.0.7

**Released 2026-06-01**

Simplifies payment handling down to a single result callback, publishes the SDK's runtime dependencies so Maven consumers resolve them automatically, and adds support for merchant-less configuration.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.7")
}
```

### 💥 Breaking Changes

- **Removed `onDeclined(PaymentResult)`** from `PaymentCallback` and `PaymentCallbackAdapter`. Terminal-confirmed approved, failed, and canceled outcomes now all arrive in `onSuccess(PaymentResult)`; distinguish them with `isSuccess()`, `isFailed()`, and `isProcessing()`. Any `onDeclined` override must be moved into `onSuccess`.
- **`onFailure(PaymentError)` is now reserved** for communication, protocol, or SDK errors where no valid transaction result exists. Move business-decline handling out of `onFailure`/`onDeclined` and into `onSuccess`.

### 🚀 New Features

- Added `PaymentResult.toPaymentError()` to convert a failed result into a `PaymentError`, so existing error-presentation logic can be reused for declines.
- Added `TaplinkConfig.create(appId, secretKey)` for integrations without a merchant ID, plus `clearMerchantId()` to remove a previously set value.

### 📦 Dependencies

- The published POM now declares the SDK's runtime dependencies as `compile` scope, so Maven/Gradle consumers resolve them transitively — no more manual declarations or `NoClassDefFoundError` at runtime:
  - `com.google.code.gson:gson:2.13.1`
  - `org.java-websocket:Java-WebSocket:1.5.3`
  - `com.github.mik3y:usb-serial-for-android:3.7.0`

> **Upgrading from ≤ 1.0.6?** If you previously added Gson, Java-WebSocket, or usb-serial-for-android manually to work around missing classes, you can remove those workarounds after upgrading.

### 🔧 Improvements

- Terminal cancellation and abort outcomes are normalized as **failed** transaction results, removing the need for a separate CANCELLED branch in your app.

### 🧭 Migration from v1.0.6

**Before (v1.0.6)**

```kotlin
client.sale(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        showApproved(result)
    }

    override fun onDeclined(result: PaymentResult) {
        showError(result.transactionResultMsg)
    }

    override fun onFailure(error: PaymentError) {
        showError(error.message)
    }
})
```

**After (v1.0.7)**

```kotlin
client.sale(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess()    -> showApproved(result)
            result.isFailed()     -> showError(result.toPaymentError().message) // includes declines & cancellations
            result.isProcessing() -> startPolling(result)
        }
    }

    override fun onFailure(error: PaymentError) {
        // Communication, protocol, and SDK errors only.
        showError(error.message)
    }
})
```

See also the [API Reference](API-REFERENCE.md) and the [v1.0.6 → v1.0.7 migration guide](README.md#migrating-from-v106).

---

## v1.0.6

**Released 2026-04-30**

Refocuses `AmountInfo` on monetary values by moving tip configuration onto the transaction request.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.6")
}
```

### 💥 Breaking Changes

- **`tipConfig` moved from `AmountInfo` to the transaction request.** `PaymentRequest` now carries `tipConfig`, and the `SaleRequest` / `PostAuthRequest` constructors now include a `TipConfig` parameter.
- Because these are Kotlin `data class`es, their generated constructors, `componentN()` methods, and `copy()` signatures changed. Code that constructs, destructures, or copies these models by position **must be recompiled and updated**.

### 🔧 Improvements

- `AmountInfo` now focuses purely on monetary values (base amount, tip, tax, surcharge, cash back); tip *interaction* settings live with the transaction request.
- Retains the v1.0.5 decline-handling behavior (`onDeclined(PaymentResult)`).

### 🧭 Migration from v1.0.5

**Before (v1.0.5)**

```kotlin
val amount = AmountInfo.of(total, currency)
    .setTipConfig(tipConfig)

val request = PaymentRequest.builder()
    .setAmount(amount)
    .build()
```

**After (v1.0.6)**

```kotlin
val amount = AmountInfo.of(total, currency)

val request = PaymentRequest.builder()
    .setAmount(amount)
    .setTipConfig(tipConfig)
    .build()
```

---

## v1.0.5

**Released 2026-04-29**

Cleanly separates terminal *declines* from *communication failures*, and adds callback adapters plus status-inspection helpers.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.5")
}
```

### 💥 Breaking Changes

- **Added the abstract method `PaymentCallback.onDeclined(PaymentResult)`.** Direct `PaymentCallback` implementations must add it, or migrate to the new `PaymentCallbackAdapter` (recommended — override only the callbacks you need).
- Made `PaymentResult.tipAmount`, `incrementalAmount`, and `totalAuthorizedAmount` **read-only** by removing their setters.

### 🚀 New Features

- `PaymentCallbackAdapter` and `ConnectionListenerAdapter` — implement only the callbacks you care about instead of every abstract method.
- `TaplinkSDK.isInitialized()` and `TaplinkSDK.getConnectionStatus()` to inspect initialization and detailed connection state.
- `AmountInfo.of(long, currency)` and `AmountInfo.of(BigDecimal, currency)` factory methods, plus a no-argument `TipConfig` constructor.
- New `PaymentEvent.TipProcessing` progress event.

### 🔧 Improvements

- Declines are delivered to `onDeclined(PaymentResult)`, while communication and SDK errors continue to use `onFailure(PaymentError)` — no more inferring the difference from an error code.

### 🧭 Migration from v1.0.4

Switch to `PaymentCallbackAdapter` and route declines to `onDeclined`:

**Before (v1.0.4)**

```kotlin
val callback = object : PaymentCallback {
    override fun onProgress(event: PaymentEvent) = Unit
    override fun onSuccess(result: PaymentResult) = showResult(result)
    override fun onFailure(error: PaymentError) = showError(error) // declines were handled here
}
```

**After (v1.0.5)**

```kotlin
val callback = object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult)  = showResult(result)
    override fun onDeclined(result: PaymentResult) = showDeclined(result) // moved here
    override fun onFailure(error: PaymentError)    = showError(error)     // comms/SDK errors only
}
```

---

## v1.0.4

**Released 2026-04-22**

Adds on-screen tipping, including suggested tip amounts by percentage or fixed value.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.4")
}
```

### 🚀 New Features

- `TipConfig` — on-screen tip control with `TipMode.ON_SALE` / `TipMode.AFTER_SALE`, tax handling, and suggested tip options.
- `TipSuggestions` with `FeeMode.RATE` / `FeeMode.AMOUNT`, so suggested tips can be percentages or fixed amounts.
- `tipConfig` added to `AmountInfo`, letting an amount object carry tip-interaction settings.

**Example**

```kotlin
val amount = AmountInfo(
    orderAmount = BigDecimal("1000"),   // $10.00 in cents
    pricingCurrency = "USD",
    tipConfig = TipConfig(
        onScreenTip = true,
        tipMode = TipMode.ON_SALE,
        suggestions = TipSuggestions(
            feeMode = FeeMode.RATE,
            values = listOf(15, 18, 20)  // 15% / 18% / 20%
        )
    )
)
```

> **Note:** In v1.0.6 `tipConfig` moves off `AmountInfo` and onto the transaction request. See [v1.0.6](#v106).

### 🔧 Improvements

- Extended request validation to cover tip amounts and tip configuration (empty/negative suggestion values, tip conflicts).

### 🐛 Bug Fixes

- Fixed cable-protocol switching so stale callbacks from a previous transport attempt can no longer modify the active attempt.

---

## v1.0.3

**Released 2026-03-27**

A major API upgrade: introduces the type-safe `TaplinkClient` with dedicated request models, replacing the general-purpose `execute(PaymentRequest, …)` flow for new integrations.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.3")
}
```

### 💥 Breaking Changes

- **Connection settings moved from `TaplinkConfig` to `ConnectionConfig`** — connection mode, timeout, automatic reconnection, retry policy, and related settings.
- **Removed `Environment` and `TaplinkException`** and revised the `PaymentError` detail model (now `PaymentError.Detail`). Code that constructs or destructures these types must be updated — catch `PaymentError` and inspect its `category`/`code`/`detail` instead of `TaplinkException`.
- **Removed/relocated internal classes** from the `impl`, `reconnect`, and `util` packages (for example `RequestConverter` → `ProtocolRequestBuilder`). Depend on `TaplinkSDK`, `TaplinkClient`, and public models rather than internal managers.

### 🚀 New Features

- `TaplinkSDK.getClient()` returns a **type-safe `TaplinkClient`** with dedicated methods: `sale`, `auth`, `forcedAuth`, `incrementalAuth`, `postAuth`, `refund`, `void`, `tipAdjust`, `abort`, `query`, and `batchClose`.
- Dedicated request models with builders and validation: `SaleRequest`, `AuthRequest`, `ForcedAuthRequest`, `IncrementalAuthRequest`, `PostAuthRequest`, `RefundRequest`, `VoidRequest`, `TipAdjustRequest`, `AbortRequest`, `BatchCloseRequest`, `QueryRequest`.
- `CardNetworkType` for CREDIT/DEBIT routing, and `PrintReceipt` with `NONE`, `MERCHANT`, `CUSTOMER`, `BOTH`, and `AUTO`.
- `PaymentResult.receiptJson` for receipt data returned by the terminal.

### 🔧 Improvements

- Centralized connection timeout, automatic reconnection, and retry settings in `ConnectionConfig`.
- Expanded the embedded USB AOA, VSP, RS232, and LAN implementations (dedicated AOA sessions, VSP handshaking, LAN connection management, service discovery, and heartbeat components).

### 🧭 Migration from v1.0.2

**1. Move connection settings to `ConnectionConfig`**

```kotlin
// Before (v1.0.2)
val sdkConfig = TaplinkConfig.create(appId, merchantId, secretKey)
    .setConnectionMode(ConnectionMode.LAN)
    .setConnectionTimeout(10_000)
    .setAutoReconnect(true)

// After (v1.0.3)
val sdkConfig = TaplinkConfig.create(appId, merchantId, secretKey)
val connectionConfig = ConnectionConfig()
    .setConnectionMode(ConnectionMode.LAN)
    .setConnectionTimeout(10_000)
    .setAutoReconnect(true)

TaplinkSDK.getInstance().init(context, sdkConfig)
TaplinkSDK.getInstance().connect(connectionConfig, listener)
```

**2. Prefer a dedicated request over `PaymentRequest`**

```kotlin
TaplinkSDK.getClient().sale(
    SaleRequest(
        referenceOrderId = orderId,
        transactionRequestId = requestId,
        amount = amountInfo
    ),
    callback
)
```

**3. Replace `TaplinkException` handling** — remove `catch (e: TaplinkException)` blocks and handle errors through `PaymentCallback.onFailure(PaymentError)`, inspecting `error.category` and `error.code`.

---

## v1.0.2

**Released 2025-12-31**

An internal stability release. **No integration changes are required** — the public class set and method signatures from v1.0.1 are unchanged, so existing call sites keep working as-is.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.2")
}
```

### 🔧 Improvements

- Reorganized the embedded cable stack into dedicated AOA, VSP, and serial layers, and added a USB Standard Host protocol implementation for broader device compatibility.
- Reorganized the network, heartbeat, and application-state monitoring components in the communication layer.

> **Recommended:** a drop-in upgrade from v1.0.1 for improved transport stability with no code changes.

---

## v1.0.1

**Released 2025-12-23**

Unifies the three cable connection modes into a single `CABLE` mode selected by `CableProtocol`, and adds connection persistence and reconnection.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.1")
}
```

### 💥 Breaking Changes

- **Consolidated `ConnectionMode.USB_AOA`, `USB_VSP`, and `RS232` into `ConnectionMode.CABLE`.** Select the cable transport with `CableProtocol` (or let the SDK auto-detect with `CableProtocol.AUTO`).
- **`getConnectionMode()` now returns `String`** (previously `ConnectionMode`) on both `TaplinkApi` and `TaplinkSDK`.
- **Removed the public `BatchCloseResult` and `ConnectionResult` models.** Use the transaction `PaymentResult` or the connection callback parameters instead.

### 🔧 Improvements

- Separated connection, payment, and response processing, and added connection persistence, cable-protocol detection, and reconnection support.
- App-to-App connections now report success **only after** the terminal INIT exchange succeeds, so `onConnected` reflects a truly ready terminal.

### 🧭 Migration from v1.0.0

```kotlin
// Before (v1.0.0)
val sdkConfig = TaplinkConfig.create(appId, merchantId, secretKey)
    .setConnectionMode(ConnectionMode.USB_AOA)
val connectionConfig = ConnectionConfig()

// After (v1.0.1)
val sdkConfig = TaplinkConfig.create(appId, merchantId, secretKey)
    .setConnectionMode(ConnectionMode.CABLE)
val connectionConfig = ConnectionConfig()
    .setCableProtocol(CableProtocol.USB_AOA)   // or CableProtocol.AUTO
```

Update any code that reads the active mode, since the return type is now `String`:

```kotlin
val mode: String = TaplinkSDK.getInstance().getConnectionMode()
```

---

## v1.0.0

**Released 2025-12-15**

The first public release of the Taplink SDK for Android — a semi-integrated payment SDK for Android POS apps.

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.0.0")
}
```

### 🚀 New Features

- **Core entry points:** `TaplinkSDK`, `TaplinkConfig`, `ConnectionConfig`, and `ConnectionListener`.
- **Three connection modes:** App-to-App (same device), LAN (local network), and Cable — with cable support for USB AOA, USB VSP, and RS232, and automatic selection via `CableProtocol.AUTO`.
- **Transaction APIs:** the general-purpose `execute(PaymentRequest, PaymentCallback)` and `query(QueryRequest, PaymentCallback)`.
- **Supported transaction actions:** SALE, REFUND, VOID, AUTH, POST_AUTH, INCREMENT_AUTH, FORCED_AUTH, TIP_ADJUST, BATCH_CLOSE, QUERY, and ABORT.
- **Result handling:** `PaymentCallback.onProgress`, `onSuccess`, and `onFailure`, plus the `PaymentResult.isSuccess()`, `isProcessing()`, and `isFailed()` outcome helpers.

### Getting Started

```kotlin
// 1. Initialize once, in Application.onCreate()
TaplinkSDK.init(context, TaplinkConfig.create(appId, merchantId, secretKey))

// 2. Connect
TaplinkSDK.connect(ConnectionConfig().setConnectionMode(ConnectionMode.APP_TO_APP), listener)

// 3. Run a transaction after connecting
TaplinkSDK.getInstance().execute(paymentRequest, paymentCallback)
```

---

## Artifact Verification

Every release is published to Maven Central. AAR and POM digests were verified against the corresponding Maven Central `.sha256` files. The `classes.jar` digest was computed from the JAR inside each AAR. Each release ships an AAR and POM (no standalone JAR); the public API is contained in the `classes.jar` embedded in the AAR.

Maven coordinate: `com.sunmi:sunbay-taplink-sdk-android:<version>` · [Browse on Maven Central](https://repo.maven.apache.org/maven2/com/sunmi/sunbay-taplink-sdk-android/)

| Version | AAR SHA-256 | Embedded `classes.jar` SHA-256 | POM SHA-256 |
|---|---|---|---|
| 1.0.0 | `13da3c11a0bd85b08ae1df685db1c38e9ce8b3833fdd6e9cd9045719f10966eb` | `456e37d6fecc9b2e59e751b0e7c6a36e5a0bcda8ebf3e7031216e522ed3847b9` | `e4bd3a961ca118ae6f0b08236126a3fdb2e24759b01be36820d40c0380465da2` |
| 1.0.1 | `7d793fd63054d37d3ec392e1bef3f0087249ee816d10d35db32565c0ee428f58` | `a6521702c7f62ca07cfa3a3735792629cfe95c1b6be3bded6f1d2ae499551f39` | `310016dc7f8abd278c19f55f3fa428ad36dd67aab2540efd6d1c685c8567fec7` |
| 1.0.2 | `af49bb31324caf5555e4d5eeb01414b8b4a09578eace5a23a935f7fd25d71b13` | `05e4831f9e0fa3c4ad27fc0abcf13cfa968f2c8864cfd3b84d16212077428b6d` | `7aeb5363648dcbd2138b6b8a6beca4390139caab2ad50cd53aef6f5f69060d52` |
| 1.0.3 | `d5c41545e15b4badc2b21b404dbb17e3a3e640104d31414a0c87463c5e3dee4c` | `de7d9d300d8fddbe3dae0259f3019c43b0051c3976b65cef41d2924433a5209a` | `06a22a59d674e2301553f602ab1b3a249d57707514d3a5c8b06975754f805402` |
| 1.0.4 | `072450418056944c8368fed4da0ab1e2499fb6b807cb91a9237db4dae5968aba` | `02b6c27c74e8a84133f3b989f4c6518bc9e22c78a7cea6e1c61f066422aef4b8` | `a7e9a0333cae199002f4a00c01a1b24859b101b343a821f13d7e276cd33851b6` |
| 1.0.5 | `913096d71a8f94a65a1affc6fd76acd191facc2797d1e6a57717f45c450d7561` | `500a501f6cc2f5ef56bafdf0718dcc4d78c89e1ab94101d3d2bf41dd6d237c5e` | `b4489547baee90e0488c2886c346febe4a58bfda480d8656a654a3d2de35fbeb` |
| 1.0.6 | `ec1d911666b5348212102b93093caea3a315ce41d98110c01bc2a1db0618efaa` | `8d501b32d4758e44a66d1680b4ab70e00d981f30c33552f6854676e40e749314` | `e18cc148b32af38783ee18cfc0a948af35779f66f6dd47ee5a3d227217a41afb` |
| 1.0.7 | `19b4a016293ecd67bd52241b264218d1496c07eea946a10a8bcb356380fac8e8` | `af80edd949d07c21fd73b498a1109a94284aed122cfd93f4bfa72b2ee72b0037` | `1b75f5d82f12087c32b1a8e36bc53cb2540ef2f2df1ab7b378fad31223c32c58` |
| 1.1.1 | `a38968db7dda540679127bfbc91a1f4dde801ae91585bbb761ca509112617c96` | `7e980b650b26fddf6544db5ecf7ce35582ae8596c04ca8a1c114959f032eec26` | `6a4bf62a0de17847fff8d56fb07fb380a092327e540331b0620cf4cfeb4f827a` |

**Method:** version-to-version changes were confirmed by comparing the public API in each release's embedded `classes.jar` and the dependencies declared in each POM, for consecutive coordinates from `1.0.0` through `1.0.7`. Internal build identifiers (e.g. `1.0.7.x`) are not public releases and are intentionally omitted.

---

For full API documentation see the [API Reference](API-REFERENCE.md); for setup and usage guides see the [README](README.md).
