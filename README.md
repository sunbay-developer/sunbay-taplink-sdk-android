# Taplink SDK for Android

[![Version](https://img.shields.io/badge/version-1.1.1-blue.svg)](https://github.com/sunbay-developer/sunbay-taplink-sdk-android)
[![Min SDK](https://img.shields.io/badge/minSdk-24-green.svg)](https://developer.android.com/about/versions/android-7.0)
[![Kotlin](https://img.shields.io/badge/kotlin-1.7.10-purple.svg)](https://kotlinlang.org/)

Taplink SDK is a payment integration SDK provided by SUNBAY for Android POS applications. It enables developers to quickly integrate payment capabilities with support for multiple connection modes and comprehensive transaction APIs.

> **[v1.1.1 on Maven Central](https://repo.maven.apache.org/maven2/com/sunmi/sunbay-taplink-sdk-android/1.1.1/)** · Released 2026-12-15.
> See the [migration checklist for v1.1.0 users](RELEASE-NOTES.md#migrating-from-v110).

**Integrating with an AI coding assistant?** Start with the [TapLink Integration Skill](https://github.com/sunbay-developer/sunbay-taplink-integration-skill) or follow the [installation steps below](#ai-assisted-integration).

## SDK-managed version metadata

Transaction requests automatically carry the TapLink SDK build version in `deviceInfo.sdkVersion`.
Integrators do not configure this value. `DeviceInfo.sdkVersion` is read-only; legacy constructor
and `copy` version inputs and deprecated `setSdkVersion` calls have no effect. Other device fields
remain configurable; `appVersion` continues to identify the integrator app. `TaplinkConfig.version`
retains its existing envelope-version behavior and does not override collected SDK metadata.

For Host implementations, preserve the received sender version before constructing a local SDK
`DeviceInfo`. A local model reports the Host dependency's build version, which can differ from
the initiating SDK. The agreed backend field is `reqHead.semiIntegratedAppInfo.sdkVersion`.
See [release notes](RELEASE-NOTES.md#v111) for migration details.


## Features

- **Integration Modes** *(v1.0.9+, explicit channel selection in v1.0.10)*
  - On-Device: business app and Tapro run on the same terminal
  - Cross-Device: Tapro is a separate PINPAD reached over an explicitly selected LAN or Cable channel
  - Sub-Screen: USB VSP connection with mandatory customer-facing screen activation

- **Complete Payment Functions**
  - Support for various transaction types (Sale, Refund, Void, Auth, etc.)
  - Card network routing: specify CREDIT or DEBIT for card payment routing (auto-detection when not specified)
  - Receipt print control: specify NONE, MERCHANT, CUSTOMER, BOTH, or AUTO (determined by Tapro app when not specified)
  - Signature routing and Skip control for Sale, Auth, and non-referenced Refund
  - Synchronous and asynchronous calling methods
  - Comprehensive transaction query functionality

- **Store-and-Forward (SAF)**
  - Per-Sale routing with `ONLINE_ONLY` or `OFFLINE_ONLY`. Tapro v1.0.6 keeps an omitted `safMode` online.
  - Terminal offline-mode, risk-limit, connectivity, and upload-mode controls
  - Masked Pending/transaction queries, single upload, upload-all task recovery, and result callbacks
  - Local acceptance returns `safStatus = APPROVED` with `transactionStatus = null`. Wait for the final upload outcome before recording issuer approval.

- **Sub_Screen (USB Customer-Facing Screen)** *(since v1.0.9)*
  - `ConnectionConfig.createSubScreenMode()` — dedicated mode that connects over USB VSP to a **remote** Tapro terminal and automatically launches Tapro's screen player as part of `connect()` (failure = connection error, code `351`)
  - For an optional screen outside Sub-Screen mode, call `TaplinkSDK.openUsbScreenPlayer()` explicitly after connecting
  - Drive ad carousel, order list, and tip selection on external display
  - See [SUB_SCREEN_INTEGRATION.md](./SUB_SCREEN_INTEGRATION.md) — connecting from a primary-screen terminal to Tapro on a secondary-screen terminal with `createSubScreenMode()`

- **Developer Friendly**
  - Clean and intuitive API design
  - Comprehensive error handling
  - Detailed integration documentation

## Quick Start

### Requirements

- Android 7.0 (API 24) or higher
- Android Studio Hedgehog or later
- JDK 11 or higher

### Installation

Add the following dependency to your app module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.1.1")
}
```

**Note:** All required permissions are declared by the SDK manifest. Normal On-Device, LAN, Cable, and Sub-Screen connections need no extra host-app dependency. If you use the QR scan APIs, add CameraX and ZXing as described in [Required host-app dependencies for QR scan](#required-host-app-dependencies-for-qr-scan).

### Basic Integration (3 Steps)

The snippets use application-defined UI and reconciliation helpers. Reconciliation calls `client.query()` with the original request ID and keeps an unknown outcome pending until confirmed.

#### Step 1: Initialize SDK

Initialize the SDK in your Application class. Supply the two app-side `BuildConfig` fields from your local secrets configuration.

```kotlin
class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        val config = TaplinkConfig.create(
            appId = BuildConfig.TAPLINK_APP_ID,
            secretKey = BuildConfig.TAPLINK_SECRET_KEY
        )

        TaplinkSDK.init(this, config)
    }
}
```

Field setters update their receiver and return it, so both separate calls and chains work:

```kotlin
config.setTimeout(30)
// Optional on Tapro v1.0.6+. Omit this line to show the terminal result page.
config.setResultDisplay(ResultDisplay.SKIP)
config.setLogEnabled(false).setLogLevel(LogLevel.INFO)
TaplinkSDK.init(context, config)
```

`ResultDisplay.AUTO` shows the Tapro result page by default. With `SKIP`, Tapro hides the result content, completes printing and any reprint prompt, and waits for card removal before returning the result. Older terminals ignore this option. It applies to the entire SDK instance.

Finish configuration before initialization. Later setters do not update an initialized SDK.
Use `copy()` for independent top-level values; see [field setter ownership](API-REFERENCE.md#field-setter-ownership).

#### Step 2: Connect to Payment Terminal

```kotlin
class MainActivity : AppCompatActivity() {
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // On-Device: business app and Tapro run on the same terminal.
        val connectionConfig = ConnectionConfig.createOnDeviceMode()
        
        TaplinkSDK.connect(connectionConfig, object : ConnectionListener {
            override fun onConnected(deviceId: String, taproVersion: String) {
                // Physical connection established.
                // Note: deviceId and taproVersion are not yet available at this point —
                // they are populated by Tapro during the first transaction (INIT).
                // Use TaplinkSDK.getConnectedDeviceId() and TaplinkSDK.getTaproVersion()
                // after the first transaction completes to read the actual values.
                Toast.makeText(this@MainActivity,
                    "Connected to Tapro",
                    Toast.LENGTH_SHORT).show()
            }
            
            override fun onDisconnected(reason: String) {
                Toast.makeText(this@MainActivity,
                    "Disconnected: $reason",
                    Toast.LENGTH_SHORT).show()
            }
            
            override fun onError(error: ConnectionError) {
                // Connection error
                Toast.makeText(this@MainActivity, 
                    error.message, 
                    Toast.LENGTH_SHORT).show()
            }
        })
    }
}
```

```kotlin
// Sub_Screen mode — connects via USB VSP and opens customer-facing screen
val connectionConfig = ConnectionConfig.createSubScreenMode()

TaplinkSDK.connect(connectionConfig, object : ConnectionListener {
    override fun onConnected(deviceId: String, taproVersion: String) {
        // Both VSP transport AND the sub-screen are ready.
        // You can now show content on the customer-facing screen
        // AND perform payment transactions.
    }

    override fun onDisconnected(reason: String) {
        // Connection lost
    }

    override fun onError(error: ConnectionError) {
        // Connection failed. If error.code == "351", the VSP link was
        // established but the sub-screen could not be opened.
    }
})
```

#### Step 3: Process Payment

```kotlin
private fun processPayment() {
    // Get TaplinkClient instance
    val client = TaplinkSDK.getClient()
    
    // Create sale request
    val requestId = java.util.UUID.randomUUID().toString().replace("-", "")
    val amount = AmountInfo()
        .setOrderAmount(BigDecimal("1000"))  // $10.00 in smallest currency unit
        .setPricingCurrency("USD")
    
    val request = SaleRequest.builder()
        .setReferenceOrderId("ORDER_${System.currentTimeMillis()}")
        .setTransactionRequestId(requestId)
        .setAmount(amount)
        .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
        .setSignatureConfig(SignatureConfig.onScreen())
        .setDescription("Product Purchase")
        .build()
    
    // Execute sale transaction
    client.sale(request, object : PaymentCallback {
        override fun onSuccess(result: PaymentResult) {
            when {
                result.isSuccess() -> runOnUiThread { showApproved(result) }
                result.isFailed() -> runOnUiThread { showDeclinedOrCancelled(result) }
                result.isProcessing() -> pollForFinalStatus(requestId)
                else -> reconcileOriginalTransaction(requestId)
            }
        }

        override fun onFailure(error: PaymentError) {
            if (error.code == "306") {
                pollForFinalStatus(requestId)
            } else {
                runOnUiThread { showTechnicalError(error) }
            }
        }

        override fun onProgress(event: PaymentEvent) {
            runOnUiThread { updateProgressUI(event.eventMsg) }
        }
    })
}
```

Callbacks can run on background threads. Dispatch UI work to the main thread. When the connection owner is destroyed, call `TaplinkSDK.disconnect()` and `TaplinkSDK.removeConnectionListener()`.

**Session `INIT`:** After a physical connection is established, the SDK runs **INIT** with Tapro on the **first payment operation** (not necessarily inside `onConnected`). If the transport drops, INIT state is cleared and the next transaction performs INIT again—avoid assuming INIT remains valid across disconnect/reconnect.

**Pre-payment readiness (v1.1.1 with Tapro v1.0.6).** For On-Device, LAN, Cable, and Sub-Screen connections, a ready terminal takes the direct payment path. If a connected terminal reports `NOT_READY`, the SDK sends one internal `INIT`. It sends the original payment once, only after initialization succeeds and a fresh status check confirms readiness.

- Preparation has a separate 60-second budget, including up to 10 seconds for the status check. Timeout returns `212`, confirmed unavailability returns `307`, and a concurrent request for the same terminal returns `305`.
- Initialization errors reach the original callback. Disconnect, SDK reinitialization, or session replacement fails the unsent payment with `213`. A late response cannot submit it.
- The SDK does not replay initialization or payment requests. The submitted payment keeps its own timeout.

**`deviceId` and `taproVersion` in `onConnected`:** These parameters are placeholders at the time `onConnected` fires. The actual device ID and Tapro version are exchanged during INIT, which happens on the first transaction. To read the real values, call `TaplinkSDK.getConnectedDeviceId()` and `TaplinkSDK.getTaproVersion()` after the first transaction completes.

---

## AI-Assisted Integration

### Recommended — TapLink Integration Skill

Use [sunbay-taplink-integration-skill](https://github.com/sunbay-developer/sunbay-taplink-integration-skill) to guide your AI coding assistant through integration in your Android project. It includes Kotlin and Java examples, Gradle setup, connection selection, SALE/query flows, lifecycle cleanup, and recovery guidance. Its verified baseline is **SDK 1.1.0 + Tapro 1.0.5**.

Run this command from your Android project and select your coding assistant when prompted:

```bash
npx skills add sunbay-developer/sunbay-taplink-integration-skill --skill taplink-integration
```

Then ask your assistant, for example:

```text
Use taplink-integration to add a $10 card SALE and original-transaction query.
Use SDK 1.1.0 and Tapro 1.0.5; the POS app and Tapro run on the same device.
Reuse this project's language, Gradle setup, order storage, and UI.
Credentials will be configured locally. Implement the wiring and compile the app.
```

For installation requirements and manual or offline installation, see the [skill README](https://github.com/sunbay-developer/sunbay-taplink-integration-skill#readme). Keep credentials in local configuration excluded from version control.

The following sections describe manual context setup and integration review.

---

### Step 1 — Load SDK Context into Your AI Tool

Choose the method that matches your tool:

#### Cursor IDE

1. In your project, create the file `.cursor/rules/taplink.mdc`
2. Paste the following content:

<details>
<summary>📋 Click to expand and copy — <code>.cursor/rules/taplink.mdc</code></summary>

````markdown
---
description: Taplink SDK integration rules for Android payment development
globs: ["**/*.kt", "**/*.java"]
alwaysApply: false
---

# Taplink SDK — Integration Rules

## Critical Rules (Never Break)
- All amounts in SMALLEST CURRENCY UNIT (cents): $10.00 → `BigDecimal("1000")`
- `transactionRequestId` MUST be globally unique per new transaction (1–32 characters) — use `java.util.UUID.randomUUID().toString().replace("-", "")`
- Never reuse `transactionRequestId` after errors 307, 308, 309, 310, 311
- Error 306 (timeout): MUST call `client.query()` BEFORE creating any new transaction
- Only import from `lib_taplink_sdk` — never import `lib_taplink_communication`
- Always call `TaplinkSDK.disconnect()` + `TaplinkSDK.removeConnectionListener()` in `onDestroy()`
- tip collection settings and `AmountInfo.tipAmount` are mutually exclusive. Sale may include an adjustment-only switch (v1.1.1).

## SDK Entry Points
```kotlin
TaplinkSDK.init(context, config)              // in Application.onCreate()
TaplinkSDK.connect(config, listener)          // in onResume()
TaplinkSDK.disconnect()                       // in onDestroy()
TaplinkSDK.getClient()                        // returns TaplinkClient for transactions
TaplinkSDK.isConnected(): Boolean
TaplinkSDK.isInitialized(): Boolean
TaplinkSDK.getConnectionStatus(): String?
```

## Sale Transaction Pattern
```kotlin
val request = SaleRequest.builder()
    .setReferenceOrderId("ORDER_${System.currentTimeMillis()}")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(AmountInfo(BigDecimal("1000"), "USD"))   // 1000 cents = $10.00
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .build()

TaplinkSDK.getClient().sale(request, object : PaymentCallback {
    override fun onProgress(event: PaymentEvent) { /* update UI */ }
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess()    -> confirmPayment(result)
            result.isProcessing() -> pollStatus(request.transactionRequestId)
            result.isFailed()     -> runOnUiThread { showDeclined(result.message) }
        }
    }
    override fun onFailure(error: PaymentError) {
        if (error.code == "306") pollStatus(request.transactionRequestId)
        else if (error.canRetryWithSameId) retry()
        else runOnUiThread { showError(error.message) }
    }
})
```

## Connection Modes
```kotlin
ConnectionConfig.createOnDeviceMode()                                      // Same terminal
ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.LAN, host, port) // Separate terminal over LAN
ConnectionConfig.createCrossDeviceMode(
    CrossDeviceStrategy.CABLE,
    cableProtocol = CableProtocol.USB_VSP
)                                                                            // Separate terminal over USB VSP
ConnectionConfig.createSubScreenMode()                                     // USB VSP plus customer display
```

## Error Handling
```kotlin
// Error 306 — timeout: MUST query before retry
if (error.code == "306") client.query(QueryRequest().setTransactionRequestId(id), ...)

// Retry rules:
// 301-305 → canRetryWithSameId=true  → retry with same transactionRequestId
// 306     → query first              → then decide based on transactionStatus
// 307-311 → canRetryWithSameId=false → use new ID for transactionRequestId
```

## TipConfig

```kotlin
TipConfig(
    useHostConfig = false,                    // Use request config (default)
    onScreenTip = true,                       // Show tip prompt on terminal
    tipMode = TipMode.ON_SALE,                // or AFTER_SALE
    tipWithTax = false,                       // Include tax in tip base
    suggestions = TipSuggestions(
        feeMode = FeeMode.RATE,               // or AMOUNT
        values = listOf(15, 18, 20),          // 15%, 18%, 20%
        names = null                          // Optional labels
    )
)
// Do NOT set AmountInfo.tipAmount when supplying tip collection options
```

## PaymentCallback — UI thread
All callback methods may run on a background thread. Always wrap UI updates:
```kotlin
override fun onSuccess(result: PaymentResult) {
    runOnUiThread { updateUI(result) }
}
```
````

</details>

3. Cursor auto-attaches this rule when you edit `.kt` or `.java` files — no further action needed.

#### GitHub Copilot

1. In your project, create or open `.github/copilot-instructions.md`
2. Add the following block:

```markdown
## Taplink SDK Integration Rules

This project uses the Taplink SDK (lib_taplink_sdk) from SUNBAY for Android payment integration.

Critical rules — always follow these when generating Taplink code:
- All amounts are in the SMALLEST CURRENCY UNIT: $10.00 USD = BigDecimal("1000") (1000 cents)
- transactionRequestId must be globally unique per new transaction (1–32 characters): always use java.util.UUID.randomUUID().toString().replace("-", "")
- onSuccess = terminal processed the request. Always check result.isSuccess() / isFailed() / isProcessing()
- onFailure = communication error ONLY. Never contains transaction results — card declines arrive via onSuccess
- Error 306 = timeout: MUST call client.query() to check status BEFORE creating any new transaction
- Error 307/308/309/310/311: NEVER reuse transactionRequestId — generate a new ID
- canRetryWithSameId=true (errors 301–305): safe to retry with the same transactionRequestId
- Only import from lib_taplink_sdk — never from lib_taplink_communication
- PaymentCallback methods run on a background thread — always use runOnUiThread {} for UI updates
- Always call TaplinkSDK.disconnect() AND TaplinkSDK.removeConnectionListener() in onDestroy()
- tip collection settings and `AmountInfo.tipAmount` are mutually exclusive. Sale may include an adjustment-only switch (v1.1.1).

Integration flow: TaplinkSDK.init() → TaplinkSDK.connect() → TaplinkSDK.getClient() → .sale()/.refund()/etc.
```

#### Other AI Tools (Claude, ChatGPT, Windsurf, etc.)

Add this README and the [API reference](./API-REFERENCE.md) to your project context. Include the [v1.1.1 release notes](./RELEASE-NOTES.md#v111) when upgrading an existing integration.

---

### Step 2 — Use Prompts to Generate Integration Code

Once context is loaded, use the following prompts to generate each part of your integration. Copy and adapt them directly.

#### 2.1 — Initialize the SDK

> **Prompt:**
> ```
> Using the Taplink SDK, write the Application class initialization code.
> App ID is "my_app_id", merchant ID is "my_merchant_id", secret key from BuildConfig.
> Enable debug logging only in debug builds.
> ```

#### 2.2 — Connect in an Activity

> **Prompt:**
> ```
> Using the Taplink SDK with LAN mode (terminal IP: 192.168.1.100, port 8443),
> write the complete connection setup for a MainActivity, including:
> - Persistent connection listener in onCreate
> - Registering TaplinkSDK.setConnectionListener(listener) before connect
> - Auto-connect in onResume if not already connected
> - Cleanup in onDestroy
> - Handling service host/port changes with automatic reconnect
> ```

#### 2.3 — Execute a Sale Transaction

> **Prompt:**
> ```
> Using the Taplink SDK, write a sale transaction for $25.00 USD paid by card.
> Include full PaymentCallback handling:
> - onProgress: show transaction stage on screen
> - onSuccess: inspect result with isSuccess/isFailed/isProcessing
> - onFailure: handle communication errors (e.g., error 306 timeout with query-first polling)
> ```

#### 2.4 — Refund a Transaction

> **Prompt:**
> ```
> Using the Taplink SDK, write a referenced refund of $10.00 for
> original transaction ID "TXN20231119001". Include full error handling.
> ```

#### 2.5 — Add On-Screen Tip

> **Prompt:**
> ```
> Using the Taplink SDK, modify a sale request to show a tip prompt on the terminal.
> Tip mode is ON_SALE, suggest 15%, 18%, 20% as options.
> ```

#### 2.6 — Handle Error 306 (Timeout Recovery)

> **Prompt:**
> ```
> Using the Taplink SDK, write a reusable pollTransactionStatus() function
> that queries the transaction status after error 306, retries every 5 seconds,
> gives up after 12 attempts, and handles SUCCESS / PROCESSING / FAILED results.
> ```

#### 2.7 — End-of-Day Batch Close

> **Prompt:**
> ```
> Using the Taplink SDK, write a batch close transaction and display
> the settlement summary (total count and total amount) on success.
> ```

---

### Step 3 — Review AI-Generated Code

Before committing AI-generated code, verify these items:

| Check | What to look for |
|-------|-----------------|
| ✅ Amount unit | `BigDecimal("1000")` for $10.00 — **not** `BigDecimal("10.00")` |
| ✅ Transaction ID | `java.util.UUID.randomUUID().toString().replace("-", "")` — not sequential integers |
| ✅ Error 306 | `client.query()` called before any new transaction attempt |
| ✅ Error 307/308 | New ID generated, not the original ID reused |
| ✅ UI thread | `runOnUiThread {}` inside every callback that touches UI |
| ✅ Lifecycle | `disconnect()` + `removeConnectionListener()` in `onDestroy()` |
| ✅ Import path | `com.sunmi.tapro.taplink.sdk.*` — no `lib_taplink_communication` imports |
| ✅ tipConfig | `amount.tipAmount` is `null` when tip collection options are set |

---

### Step 4 — Test Integration

Run through this checklist before going to QA:

- [ ] SDK initializes without crashing (`TaplinkSDK.isInitialized()` returns `true`)
- [ ] Connection succeeds and `onConnected` fires (`TaplinkSDK.isConnected()` returns `true`)
- [ ] Sale transaction completes and `onSuccess` receives a result with `isSuccess() == true`
- [ ] Disconnect triggers `onDisconnected` callback
- [ ] Reconnect after disconnect works without app restart
- [ ] Error 306 scenario handled — query is called, not a blind retry
- [ ] All amounts display correctly (not 100x inflated)

---

## Connection Modes

### On-Device Mode

For Android all-in-one devices where POS app and Tapro run on the same device.

```kotlin
val connectionConfig = ConnectionConfig.createOnDeviceMode()

TaplinkSDK.connect(connectionConfig, connectionListener)
```

**Features:**
- Millisecond-level latency
- Automatic detection
- No additional configuration required

`ConnectionMode.APP_TO_APP` and `ConnectionConfig.createAppMode()` remain available for backward compatibility, but new integrations should use `ON_DEVICE`.

### Cross-Device over Cable

For traditional POS devices connected to payment terminals via USB or serial cable.

```kotlin
val connectionConfig = ConnectionConfig.createCrossDeviceMode(
    CrossDeviceStrategy.CABLE,
    cableProtocol = CableProtocol.USB_VSP
)

TaplinkSDK.connect(connectionConfig, connectionListener)
```

**Supported Protocols:**
- USB AOA (Android Open Accessory 2.0)
- USB-VSP (USB Virtual Serial Port)
- RS232 (USB serial adapter, hex-framed payload)

**Protocol selection:** Since v1.0.10, the SDK does not auto-detect the cable protocol. Select
`USB_VSP`, `RS232`, or `USB_AOA` to match the Tapro terminal configuration.

**RS232 link behavior (summary):**
- Opening the USB serial port is not enough for `onConnected`: the stack waits for **peer liveness** via lightweight markers `##TAPLINK_HSK_REQ##` / `##TAPLINK_HSK_ACK##`, or **application payload** (hex-framed business data) after markers are stripped from the byte stream.
- While connected, periodic REQ and a **peer silence** watchdog (default **5 seconds** without handshake or payload after peer activity; adjust `RS232_HSK_PEER_SILENCE_MS` in `SerialServiceKernel` if you maintain a fork) help detect a dead or unplugged far end. USB attach checks and I/O errors complement this.
- Ensure the host app has **USB host** support and grants **USB permission** when the system prompts; RS232 uses standard Android USB serial probing (e.g. FTDI, CH340, PL2303).

**USB recovery (v1.1.1).** A read, write, or probe failure on an established USB VSP, RS232 USB serial, AOA, or Sub-Screen link allows one silent recovery attempt within 10 seconds. Confirmed physical detachment ends recovery immediately, regardless of `autoReconnect`. The listener receives one `onDisconnected` notification (code `213`). Plug the cable back in and call `connect()` explicitly. Submitted payments retain their callbacks, request IDs, and deadlines. On `306`, query the original ID before deciding how to proceed.

### Cross-Device over LAN

For POS devices connected to payment terminals via local network (wired/wireless).

```kotlin
private val connectionListener = object : ConnectionListener {
    override fun onConnected(deviceId: String, taproVersion: String) { }
    override fun onDisconnected(reason: String) { }
    override fun onError(error: ConnectionError) { }
}

private fun connectLan(manualHost: String? = null, manualPort: Int? = null) {
    val config = ConnectionConfig.createCrossDeviceMode(CrossDeviceStrategy.LAN)

    // If user entered host/port, use user input first.
    if (!manualHost.isNullOrBlank()) {
        config.setHost(manualHost)
    }
    if (manualPort != null) {
        config.setPort(manualPort)
    }

    // Important: register global listener, then pass the same listener to connect().
    // This is required for runtime service-address-change auto reconnect.
    TaplinkSDK.setConnectionListener(connectionListener)
    TaplinkSDK.connect(config, connectionListener)
}

// Example A: user manually specifies 8443
connectLan(manualHost = "192.168.1.100", manualPort = 8443)

// Example B: no manual port, SDK uses cached/discovered LAN address
connectLan()
```

**Features:**
- TLS encryption
- mDNS auto-discovery
- Automatic IP/port update handling

**Behavior Notes:**
- Manual host/port is applied first when provided by the user.
- During runtime, when mDNS reports that the same terminal moved to a new host/port (for example 8443 -> 8444), the SDK can reconnect automatically.
- For address-change auto reconnect, you must both call `TaplinkSDK.setConnectionListener(listener)` and pass a listener in `TaplinkSDK.connect(config, listener)`.

**LAN takeover (v1.1.1).** When another client takes ownership, the displaced session stops silent recovery, background discovery, and automatic reconnection. Unsent transactions fail with `213`. The listener receives one `onDisconnected` notification with reason `TAKEN_OVER` (code `213`). Submitted payments keep their original callbacks, IDs, and deadlines.

### Sub-Screen Mode

Use `ConnectionConfig.createSubScreenMode()` for a remote Tapro terminal connected by USB VSP with a customer-facing display. `onConnected` is delivered only after both the VSP link and screen player are ready; error `351` means the screen player could not be opened.

## LAN Address Acquisition (Discovery & QR Scan)

*New in v1.0.8.* Instead of asking the user to type an IP address and port, the SDK can obtain the LAN terminal address for you in two ways:

- **mDNS auto-discovery** — scan the local network for Taplink terminals and list them.
- **QR code scan** — open the built-in camera scanner and read a `lan://host/port` QR code shown by the terminal (Tapro).

> **Design principle — return, don't connect:** These two APIs **return the resolved `host`/`port`** through a `DiscoveryListener`; they do **not** open a connection themselves. This lets you auto-fill your address input fields (and persist them), then establish the connection with the **standard LAN flow** shown above. This keeps a single, predictable connection code path.

### Option 1 — mDNS Discovery (`discoverLanServices`)

Runs a one-shot mDNS (Android NSD) discovery of `_taplink._tcp` services and returns all resolved services. Discovery times out automatically after 15 seconds.

```kotlin
TaplinkSDK.discoverLanServices(object : DiscoveryListener {
    override fun onDiscovered(services: List<DiscoveredService>) {
        runOnUiThread {
            if (services.isEmpty()) {
                showMessage("No Taplink terminals found on the network")
                return@runOnUiThread
            }
            // Pick one (e.g. let the user choose, or take the first)
            val target = services.first()   // DiscoveredService(name, host, port)

            // 1) Auto-fill your address input fields
            hostInput.setText(target.host)
            portInput.setText(target.port.toString())

            // 2) Persist if needed, then connect with the standard LAN flow
            connectLan(manualHost = target.host, manualPort = target.port)
        }
    }

    override fun onError(error: ConnectionError) {
        runOnUiThread { showMessage(error.message) }
    }
})
```

### Option 2 — QR Code Scan (`scanLanQrCode`)

Opens the SDK's built-in full-screen camera scanner and reads a `lan://host/port` QR code (displayed by Tapro on the terminal). The scanned address is returned as a **single-element list**. The SDK requests the `CAMERA` permission and manages the scanner Activity for you.

```kotlin
TaplinkSDK.scanLanQrCode(object : DiscoveryListener {
    override fun onDiscovered(services: List<DiscoveredService>) {
        runOnUiThread {
            val target = services.firstOrNull() ?: return@runOnUiThread
            hostInput.setText(target.host)
            portInput.setText(target.port.toString())
            connectLan(manualHost = target.host, manualPort = target.port)
        }
    }

    override fun onError(error: ConnectionError) {
        runOnUiThread {
            when (error.code) {
                "E504" -> { /* user cancelled the scan — no message needed */ }
                "E505" -> showMessage("Camera permission denied")
                "E506" -> showMessage("No usable camera available on this device")
                else   -> showMessage(error.message)
            }
        }
    }
})
```

> **Show the real error:** Distinguish a genuine user cancel (`E504`) from a real failure (permission denied, no camera). Do not collapse every error into a single "cancelled or invalid" message.

### One-call variants (discover/scan AND connect)

If you prefer the SDK to connect immediately without backfilling your own fields, use the connect-in-one-step variants. They report the outcome through a `ConnectionListener` instead:

```kotlin
// mDNS discover, then connect to the first service that succeeds
TaplinkSDK.autoDiscoverAndConnect(connectionListener)

// Scan a lan:// QR code, then connect to it
TaplinkSDK.scanAndConnect(connectionListener)
```

Call `TaplinkSDK.disconnect()` to cancel an in-progress discovery or scan session.

### Required host-app dependencies for QR scan

The QR scanner is built on **CameraX** and **ZXing**. These are `implementation` dependencies inside the SDK and are **not** exposed transitively through the published AAR. To use `scanLanQrCode` / `scanAndConnect`, add them to your app module's `build.gradle.kts`:

```kotlin
dependencies {
    // Taplink SDK
    implementation("com.sunmi:sunbay-taplink-sdk-android:1.1.1")

    // Required only if you use the QR scan APIs
    val cameraxVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
    implementation("com.google.zxing:core:3.5.3")
}
```

> **Notes:**
> - The `CAMERA` permission and the scanner Activity are already declared in the SDK's manifest — no manifest changes are required in your app.
> - mDNS discovery (`discoverLanServices` / `autoDiscoverAndConnect`) needs **no extra dependency** — it uses Android's built-in NSD.
> - The scanner selects a back camera when available, then a front camera, then the first available camera. If the device reports no usable camera, `onError` returns code `E506`.

### Discovery / Scan error codes

| Code | Meaning | Applies to |
|------|---------|------------|
| `E501` | No services found / discovery failed | Discovery |
| `E502` | All discovered services failed to connect | `autoDiscoverAndConnect` |
| `E503` | Another discovery/scan operation is already in progress | Discovery & Scan |
| `E504` | Scan cancelled by the user | QR Scan |
| `E505` | Camera permission denied | QR Scan |
| `E506` | No usable camera available on this device | QR Scan |

## Determining Transaction Result

For SAF, check `safStatus` when `transactionStatus` is null. See [local acceptance and final results](#store-and-forward-saf). For online payments, use the following callbacks.

- **`onSuccess(result)`** — Tapro received and processed the request. Inspect `result` to determine the outcome.
- **`onFailure(error)`** — Communication or technical error. No response was received from the terminal.
- **`onProgress(event)`** — Transaction is in progress (card read, PIN entry, etc.).

| Callback | Meaning | Action |
|----------|---------|--------|
| `onSuccess` | Terminal returned a transaction result | Inspect `result.isSuccess()` / `isFailed()` / `isProcessing()` |
| `onFailure` | Communication error — no result received | Check `error.code` for retry guidance |
| `onProgress` | Transaction stage update | Update UI with progress |

```kotlin
client.sale(request, object : PaymentCallback {
    override fun onSuccess(result: PaymentResult) {
        // Terminal processed the request — inspect result for the actual outcome
        when {
            result.isSuccess()    -> handleApproved(result)      // Transaction approved
            result.isFailed()     -> handleDeclined(result)      // Transaction declined/cancelled
            result.isProcessing() -> pollForFinalStatus(result)  // Still processing — poll with query()
        }
    }

    override fun onFailure(error: PaymentError) {
        // Communication error — no response received from terminal.
        // This is NOT a card decline — declines arrive via onSuccess with isFailed().
        when {
            error.code == "306" -> {
                // Timeout — query transaction status before retrying
                pollTransactionStatus(request.transactionRequestId)
            }
            error.canRetryWithSameId -> retryWithSameRequest()
            else -> handleError(error) // Check the outcome before starting a new transaction.
        }
    }

    override fun onProgress(event: PaymentEvent) {
        runOnUiThread { updateProgressUI(event.eventMsg) }
    }
})
```

> **Key point:** `onSuccess` does NOT mean "approved" — it means the terminal processed your request. Always check `result.isSuccess()`, `result.isFailed()`, or `result.isProcessing()` to determine the actual outcome. Cancelled/aborted transactions arrive as `isFailed()`. `onFailure` fires **only** for communication errors (connection lost, timeout, invalid request).
>
> For a complete API reference with all request/response fields, see [API-REFERENCE.md](./API-REFERENCE.md).

## Transaction Types

### Sale Transaction

The most common payment transaction type. For card payments, specify `paymentMethod` as `PaymentCategory.CARD`.

```kotlin
val client = TaplinkSDK.getClient()

val amount = AmountInfo()
    .setOrderAmount(BigDecimal("1000")) // $10.00 in cents
    .setPricingCurrency("USD")

val request = SaleRequest.builder()
    .setReferenceOrderId("ORDER_${System.currentTimeMillis()}")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(amount)
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .setDescription("Product Purchase")
    .build()

client.sale(request, paymentCallback)
```

### Signature Configuration (Sale/Auth only)

*Since v1.0.8,* use `SignatureConfig` to choose per-transaction signature routing. It controls **two** independent behaviors on Tapro: whether the on-screen e-signature page is shown, and whether a signature line is printed on the receipt (also reflected as `printSignatureLine` in `receiptJson`).

#### Quick start with factory methods:

```kotlin
// Always capture on terminal screen
val config = SignatureConfig.onScreen()

// Capture on screen only for amounts > $50.00
val config = SignatureConfig.onScreenAbove(BigDecimal("5000"))

// Always print signature line on receipt
val config = SignatureConfig.onReceipt()

// Print signature line on receipt only for amounts > $50.00
val config = SignatureConfig.onReceiptAbove(BigDecimal("5000"))

// Never collect signature
val config = SignatureConfig.none()

// Use the terminal's configured signature settings (default)
val config = SignatureConfig.useHostConfig()
```

#### Signature Skip control (v1.1.1)

On Tapro v1.0.6+, `SignatureConfig.onScreen().setAllowSkip(false)` hides **Skip** and blocks the back key. The default (`null`) and `true` show **Skip**. The option applies even with `useHostConfig = true` whenever an on-screen signature is requested. It does not change when or where a signature is required.

> If the cardholder cannot sign with Skip disabled, Tapro rejects `ABORT` at this stage. Restarting the terminal exits the screen and leaves the transaction outcome uncertain. An unsigned offline Sale is discarded on restart. On `306`, query first. For a retry after `307` or `308`, use a new request ID and set `allowSkip` again.

#### SignatureConfig behavior:

- **`SignatureEntryLocation.ON_SCREEN`** — force the on-screen e-signature flow.
  - E-signature page: **always shown**.
  - Receipt signature line: printed **only when a signature was actually captured**.
- **`SignatureEntryLocation.ON_RECEIPT`** — skip the on-screen e-signature flow.
  - E-signature page: **never shown**.
  - Receipt signature line: **always printed** for handwriting.
- **`SignatureEntryLocation.NONE`** — never collect a signature.
  - E-signature page: **never shown**.
  - Receipt signature line: **never printed**.
- **Not set / `useHostConfig()` (default)** — fall back to the terminal's signature settings:
  - Only applies when the transaction is approved and is **not** an EBT transaction.
  - If the terminal capture method is `ON_SCREEN`: show the e-signature page when the terminal is set to *always require signature*, otherwise only when the CVM result is `SIGNATURE`.
  - If the terminal capture method is `ON_RECEIPT`: print the receipt signature line when *always require signature* is set, otherwise only when the CVM result is `SIGNATURE`.

> **Note:** When `signatureConfig` is set (with a non-`null` `entryLocation`), it **overrides** the terminal's signature settings for that single transaction. The CVM-result fallback only applies when `signatureConfig` is not set or `useHostConfig()` is used. EBT transactions never collect a signature.

#### Usage examples:

```kotlin
val sale = SaleRequest.builder()
    .setReferenceOrderId("ORDER_1001")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(AmountInfo.of(1000L, "USD"))
    .setSignatureConfig(SignatureConfig.onReceipt())
    .build()

val auth = AuthRequest.builder()
    .setReferenceOrderId("AUTH_1001")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(
        AuthAmountInfo()
            .setAuthAmount(BigDecimal("5000"))
            .setPricingCurrency("USD")
    )
    .setSignatureConfig(SignatureConfig.onScreen())
    .build()

// Require signature only for transactions > $100
val premiumSale = SaleRequest.builder()
    .setReferenceOrderId("ORDER_2001")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(AmountInfo.of(15000L, "USD"))
    .setSignatureConfig(SignatureConfig.onScreenAbove(BigDecimal("10000")))
    .build()
```

### Tip Configuration

When you want the terminal to collect tip interactively, set top-level `tipConfig` on `SaleRequest` or `PostAuthRequest`. Collection options require `amount.tipAmount` to be absent.

When the tip amount is already known, keep `orderAmount` as the pre-tip order subtotal and set `amount.tipAmount` separately. Tapro receives the amount breakdown, calculates the final transaction total, and returns that total in the transaction result. If tip is folded into `orderAmount`, tax may also be calculated on the tip portion.

```kotlin
val request = SaleRequest(
    referenceOrderId = "ORDER001",
    transactionRequestId = java.util.UUID.randomUUID().toString().replace("-", ""),
    amount = AmountInfo(
        orderAmount = BigDecimal("1000"),
        pricingCurrency = "USD",
    ),
    tipConfig = TipConfig(
        onScreenTip = true,
        tipMode = TipMode.ON_SALE,
        suggestions = TipSuggestions(
            feeMode = FeeMode.RATE,
            values = listOf(15, 18, 20)
        )
    ),
)
```

#### TipConfig Field Reference

**`TipConfig`**

| Field | Type | Required | Default | Description |
|-------|------|----------|---------|-------------|
| `useHostConfig` | `Boolean` | ❌ | `false` | Selects terminal or per-request tip collection settings. On terminals that support sign-in policy, this also selects the source of the online card Sale adjustment switch. |
| `onScreenTip` | `Boolean` | ❌ | `false` | Whether to enable on-screen tip prompt. `true` → show terminal tip screen; `false` → customer writes tip on receipt. |
| `tipMode` | `TipMode` | ❌ | `ON_SALE` | When the tip is collected. `ON_SALE` — collected during the sale; `AFTER_SALE` — collected after the sale completes via `TipAdjust` transaction. |
| `tipWithTax` | `Boolean` | ❌ | `false` | Whether tip percentage is calculated on amount including tax. Only applies when `feeMode=RATE`. |
| `suggestions` | `TipSuggestions?` | ❌ | `null` | Predefined tip options displayed to the customer. When provided and `onScreenTip=true`, shown as selectable buttons on screen; when `onScreenTip=false`, printed on receipt. |
| `allowTipAdjustment` | `Boolean?` | ❌ | `null` | Per-Sale adjustment switch. See [Sale adjustment policy](#sale-adjustment-policy-v111). |

**`TipSuggestions`**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `feeMode` | `FeeMode` | ✅ | How the `values` are interpreted. `RATE` — percentage (e.g., `15` = 15%); `AMOUNT` — fixed amount in smallest currency unit (e.g., `100` = $1.00). |
| `values` | `List<Int>` | ✅ | List of suggested tip options. E.g., `[15, 18, 20]` for percentages or `[100, 200, 500]` for fixed amounts (cents). |
| `names` | `List<String>?` | ❌ | Optional labels for each suggestion value, e.g., `["Acceptable", "Good", "Great"]`. Position must correspond to entries in `values`. |

**`TipMode` Enum**

| Value | Description |
|-------|-------------|
| `ON_SALE` | Tip is collected during the sale flow. The total charged to the card includes the tip. |
| `AFTER_SALE` | Tip is adjusted after the sale authorization. Use in combination with `TipAdjust` transaction. |

**`FeeMode` Enum**

| Value | Description |
|-------|-------------|
| `RATE` | Suggestion values are tip percentages. `15` means 15% of the order amount. |
| `AMOUNT` | Suggestion values are fixed tip amounts in the smallest currency unit (cents). `100` means $1.00 USD. |

Keep a known tip in `amount.tipAmount`, separate from `orderAmount`. Omit all tip collection options when sending a known amount.

#### Sale adjustment policy (v1.1.1)

```kotlin
val tips = TipConfig(allowTipAdjustment = true) // also valid with an existing amount.tipAmount
val hostTips = TipConfig(useHostConfig = true) // use terminal policy, omit amount.tipAmount
```

Pass the configuration to `SaleRequest.Builder.setTipConfig`. Java callers can use `new TipConfig().setAllowTipAdjustment(true)`. The SDK sends an explicit `true` or `false` and omits an unspecified switch. Passing the switch alone preserves the terminal’s existing tip collection and receipt settings.

For an online semi-integrated card Sale on Tapro terminals that support sign-in policy, `useHostConfig = true` selects the adjustment setting received at sign-in, even when the request specifies the opposite value. With `useHostConfig = false` or omitted, the terminal uses the per-Sale switch. It sends the selected `true` or `false` to the processor and omits the field if the selected source has no value. Older terminals that support only the per-Sale switch use the request value in both modes.

---

### Sale surcharge rate (v1.1.1)

On Tapro v1.0.6+, call `SaleRequest.Builder.setSurchargeConfig(SurchargeConfig(useHostConfig = false, surchargeRate = BigDecimal("3.5")))` for a 3.5% rate. With `useHostConfig = true`, Tapro uses its configured rate and ignores the request rate.

- Tapro multiplies `orderAmount + taxAmount + customFee` by the percentage and rounds down to a whole minor unit. The total includes the returned `amount.surchargeAmount`. An unconfigured terminal rate or a calculated amount of zero lets the Sale proceed without a surcharge. The SDK and Tapro impose no rate cap. Integrators must enforce applicable limits.
- Use `surchargeConfig` only for Sale. Omit `amount.surchargeAmount` entirely, including zero. An explicit rate must be positive when `useHostConfig = false`. Invalid combinations throw `TransactionRequestValidationException` from `SaleRequest.Builder.build()` or return `302` through `execute()`.
- For a debit card, the default `onSurchargeRemovalRequired` implementation leaves confirmation to Tapro. Return `true` to show a POS prompt as well. Call `decision.accept()` to remove the fee and continue or `decision.reject()` to cancel. The first answer wins. No answer within `info.timeoutSeconds` (60 seconds) cancels the Sale. Dismiss the prompt on `PaymentEvent.SurchargeRemovalResolved` through `onProgress`.

### Refund Transaction

Supports full and partial refunds. For card refunds, specify `paymentMethod` as `PaymentCategory.CARD`.

**Referenced Refund** (with original transaction ID):

```kotlin
val amount = AmountInfo()
    .setOrderAmount(BigDecimal("500")) // $5.00 in cents
    .setPricingCurrency("USD")

val request = RefundRequest.referencedBuilder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setOriginalTransactionId("TXN20231119001")
    .setAmount(amount)
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .setDescription("Product Return")
    .build()

client.refund(request, paymentCallback)
```

**Non-Referenced Refund** (requires card swipe):

```kotlin
val amount = AmountInfo()
    .setOrderAmount(BigDecimal("500")) // $5.00 in cents
    .setPricingCurrency("USD")

val request = RefundRequest.nonReferencedBuilder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setReferenceOrderId("REFUND_${System.currentTimeMillis()}")
    .setAmount(amount)
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .setDescription("Offline Refund")
    .build()

client.refund(request, paymentCallback)
```

### Void Transaction

Cancel a same-day transaction (faster than refund, no online authorization required).

```kotlin
val request = VoidRequest.builder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setOriginalTransactionId("TXN20231119001")
    .setDescription("Cancel Transaction")
    .build()

client.void(request, paymentCallback)
```

**Note:** Void is only available for same-day transactions. Use Refund for cross-day transactions.

### Authorization (Pre-Auth)

Freeze funds without actual deduction, commonly used for hotels and car rentals.

```kotlin
val amount = AuthAmountInfo()
    .setAuthAmount(BigDecimal("5000")) // $50.00 in cents
    .setPricingCurrency("USD")

val request = AuthRequest.builder()
    .setReferenceOrderId("AUTH_${System.currentTimeMillis()}")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(amount)
    .setDescription("Hotel Reservation")
    .build()

client.auth(request, paymentCallback)
```

### Post-Authorization

Complete authorization and perform actual deduction.

```kotlin
val amount = AmountInfo()
    .setOrderAmount(BigDecimal("4500")) // $45.00 in cents
    .setPricingCurrency("USD")

val request = PostAuthRequest.builder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setOriginalTransactionId("TXN20231119002")
    .setAmount(amount)
    .setDescription("Complete Hotel Payment")
    .build()

client.postAuth(request, paymentCallback)
```

### Query Transaction

Query transaction status, especially useful for timeout scenarios.

> **Background Processing:** The query operation is processed entirely in the background by Tapro — it does **not** bring the Tapro app to the foreground or display any UI. The result is returned directly through the callback without activity launch.
>
> ⚠️ **Important:** Since Tapro does not display any UI during query, you **must** implement your own loading/waiting indicator in your app (e.g., a progress spinner or "Querying transaction status..." message) while waiting for the query callback to return.

```kotlin
val query = QueryRequest()
    .setTransactionRequestId(originalRequestId)

client.query(query, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess() -> handleSuccess(result)
            result.isProcessing() -> continuePolling()
            result.isFailed() -> handleFailure(result)
            else -> reconcileSafStatus(result.safStatus)
        }
    }
    
    override fun onFailure(error: PaymentError) {
        // Handle query error
    }
})
```

### Batch Close

End-of-day settlement to close the current batch.

```kotlin
val request = BatchCloseRequest.builder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setDescription("Batch Close")
    .setPrintReceipt(PrintReceipt.BOTH)
    .build()

client.batchClose(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isProcessing() -> return pollForFinalStatus(result)
            result.isFailed() -> return handleFailure(result)
            !result.isSuccess() -> return handleUnknownStatus(result)
        }
        val batchInfo = result.batchCloseInfo
        runOnUiThread {
            showBatchSummary(
                batchNo = result.batchNo,
                totalCount = batchInfo?.totalCount,
                totalAmount = batchInfo?.totalAmount
            )
        }
    }
    
    override fun onFailure(error: PaymentError) {
        when (error.code) {
            "317" -> reviewPendingItems(error.safPendingSummary)
            "306" -> reconcileOriginalTransaction(request.transactionRequestId)
            else -> handleError(error)
        }
    }
})
```

`BatchCloseRequest.printReceipt` is optional and defaults to `AUTO`.

| Value | Batch Close behavior |
|---|---|
| `AUTO` | Use the current Tapro batch report setting |
| `BOTH` | Print both total and detail reports |
| `TOTAL` | Print the total report only |
| `DETAIL` | Print the transaction detail report only |
| `NONE` | Do not print a batch report |

`MERCHANT` and `CUSTOMER` apply to transaction receipts and are rejected for Batch Close.

### Abort Transaction

In v1.1.1, supply only the in-progress payment ID as `originalTransactionRequestId`. Abort needs no new `transactionRequestId`.

Cancel an in-progress transaction **before** it reaches the payment gateway (e.g., while waiting for card tap). Once the gateway request is sent, use Void (same-day) or Refund (cross-day) to reverse instead.

```kotlin
val request = AbortRequest.builder()
    .setOriginalTransactionRequestId("TXN_ORIGINAL_ID") // transactionRequestId of the in-progress transaction
    .setDescription("User cancelled")
    .build()

client.abort(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess() -> clearPendingTransaction()
            result.isProcessing() -> queryOriginalPayment()
            result.isFailed() -> handleFailure(result)
            else -> queryOriginalPayment()
        }
    }

    override fun onFailure(error: PaymentError) {
        // Verify the original payment before deciding on any reversal.
        queryOriginalPayment()
    }
})
```

**Note:** Abort only works in pre-authorization stages (card detection, PIN entry). It cannot cancel a transaction that has already been authorized online.

### Tip Adjustment

Adjust the tip amount after a sale is authorized. Typically used when a customer writes a tip on a printed receipt after signing.

```kotlin
val request = TipAdjustRequest.builder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setOriginalTransactionId("TXN20231119001")  // original sale transaction ID
    .setTipAmount(BigDecimal("200"))              // $2.00 (smallest currency unit)
    .setDescription("Tip adjustment")
    .build()

client.tipAdjust(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess() -> runOnUiThread { showTipConfirmation(result.amount?.tipAmount) }
            result.isProcessing() -> pollForFinalStatus(result)
            result.isFailed() -> handleFailure(result)
            else -> handleUnknownStatus(result)
        }
    }

    override fun onFailure(error: PaymentError) {
        handleError(error)
    }
})
```

**Note:** The original Sale must be in the current open batch and its [adjustment policy](#sale-adjustment-policy-v111) must allow the change. Pass the original Sale’s `transactionId` as `originalTransactionId`.

### Incremental Authorization

Increase the authorized amount on an existing Pre-Auth transaction. Commonly used in hotels for additional charges (e.g., room service, minibar).

```kotlin
val amount = AmountInfo()
    .setOrderAmount(BigDecimal("5000"))  // $50.00 additional (smallest currency unit)
    .setPricingCurrency("USD")

val request = IncrementalAuthRequest.builder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setOriginalTransactionId("TXN20231119002")  // original Auth transaction ID
    .setAmount(amount)
    .setDescription("Incremental auth — room service")
    .build()

client.incrementalAuth(request, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        when {
            result.isSuccess() -> runOnUiThread { updateAuthorizedAmount(result.amount?.transAmount) }
            result.isProcessing() -> pollForFinalStatus(result)
            result.isFailed() -> handleFailure(result)
            else -> handleUnknownStatus(result)
        }
    }

    override fun onFailure(error: PaymentError) {
        handleError(error)
    }
})
```

## Error Handling

The SDK separates **transaction outcomes** (always in `onSuccess`) from **communication errors** (always in `onFailure`).

### Transaction Outcomes via onSuccess

All requests that Tapro receives and processes return through `onSuccess`, regardless of whether the transaction was approved, declined, or cancelled:

```kotlin
override fun onSuccess(result: PaymentResult) {
    when {
        result.isSuccess()    -> handleApproved(result)      // Approved — fulfill the order
        result.isFailed()     -> handleDeclined(result)      // Declined/cancelled/failed
        result.isProcessing() -> pollForFinalStatus(result)  // Still processing — query later
    }
}
```

### Communication Errors via onFailure

`onFailure` fires **only** when the SDK cannot deliver the request or receive a response — connection lost, timeout, invalid configuration, etc.

```kotlin
override fun onFailure(error: PaymentError) {
    when (error.code) {
        "306" -> client.query(
            QueryRequest().setTransactionRequestId(originalRequestId),
            queryCallback
        )
        "317" -> runOnUiThread { reviewPendingItems(error.safPendingSummary) }
        else -> runOnUiThread { reviewFailureBeforeRetry(error) }
    }
}
```

### Common Error Codes

The SDK uses a segmented error code design for quick problem identification.

**Note:** Error code **100** indicates success, not an error. Error codes **20x-39x** are actual errors.

#### Error Code Ranges

| Code Range | Error Type | Description |
| --- | --- | --- |
| **100** | Success | Operation successful (not an error) |
| **20x** | Initialization | SDK initialization issues |
| **21x** | Connection State | Connection state management and failures |
| **23x** | App-to-App Mode | Same-device connection issues |
| **24x** | LAN Mode | Network connection issues |
| **25x** | Cable Mode | USB/Serial cable connection issues |
| **30x** | Transaction | Transaction processing errors |
| **35x** | Control Action | Connected Tapro does not support a read-only control action |

#### Quick Reference

**Initialization Issues:**

| Code | Issue | Solution |
| --- | --- | --- |
| 201 | SDK not initialized | Call `TaplinkSDK.init()` |
| 202 | SDK service error | Restart application |
| 203 | Tapro initialization failed | Reconnect |

**Connection Issues:**

| Code | Issue | Solution |
| --- | --- | --- |
| 211-213 | Connection state error | Check connection state, call `connect()` |
| 214, 221 | Connection failed | Check network/device/credentials |
| 231-232 | App-to-App mode failed | Install Tapro app or restart device |
| 241-242 | LAN mode failed | Check network and IP address |
| 251-255 | Cable mode failed | Check cable connection and USB permissions |
| 351 | Sub-Screen open failed | Check the USB customer-facing display and reconnect |

**Transaction Issues:**

| Code | Issue | Solution | Retry Rule |
| --- | --- | --- | --- |
| 301-305 | Parameter/Send error | Check parameters and network | ✅ Same ID OK |
| 306 | Response timeout | **Query status first** | ⚠️ Query then decide |
| 307-311 | Transaction failed | Review details, retry with new ID | ❌ Must use new ID |
| 317 | Pending SAF items block batch close | Inspect `error.safPendingSummary` and clear pending items by upload or eligible local void | Retry batch close with the original batch request ID after the queue clears |

**Retry Rules:**
- ✅ **Same ID OK**: Safe to retry with the same `transactionRequestId`
- ⚠️ **Query then decide**: Query transaction status before retrying
- ❌ **Must use new ID**: Must use a new `transactionRequestId` to prevent duplicate charges

## Important Concepts

### Amount Units

All amount fields must use the **smallest currency unit**:

- **USD**: Cents (1 Dollar = 100 Cents)
- **EUR**: Cents (1 Euro = 100 Cents)
- **JPY**: Yen (1 Yen = 1 Yen)
- **CNY**: Fen (1 Yuan = 100 Fen)

**Example:**

```kotlin
// Correct: $12.34 = 1234 cents
val amount = AmountInfo()
    .setOrderAmount(BigDecimal("1234"))  // 1234 cents = $12.34
    .setPricingCurrency("USD")

// Wrong: Using base currency unit
val wrongAmount = AmountInfo()
    .setOrderAmount(BigDecimal("12.34"))  // Wrong! This will be interpreted as $0.1234
    .setPricingCurrency("USD")
```

### Amount Field Guidance

- **`orderAmount`**: Use the base order amount only. Do not include tip here when the tip is a separate amount.
- **`tipAmount`**: When the tip is known upfront, set it separately from `orderAmount`. Tapro uses the breakdown to calculate the final total transaction amount and returns that total in the transaction result. If tip is already included in `orderAmount`, tax may also be calculated on the tip portion.
- **`surchargeAmount`**: When a surcharge is provided and the customer pays with a **Debit Card**, Tapro removes the surcharge amount from the transaction before completion.

### Order ID vs Transaction Request ID

- **referenceOrderId**: Merchant order number (one order can contain multiple transactions)
- **transactionRequestId**: Globally unique ID for each new transaction (1–32 characters). Longer IDs fail locally with `302`. A UUID without hyphens fits in 32 characters.

**Example:**

```kotlin
val orderId = "ORDER001"

// Sale transaction
val saleRequest = SaleRequest.builder()
    .setReferenceOrderId(orderId)           // Same
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", "")) // Different
    .setAmount(amount)
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .build()

// Refund transaction (same order)
val refundRequest = RefundRequest.referencedBuilder()
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))  // Different
    .setOriginalTransactionId(originalTxnId)   // Reference original transaction
    .setAmount(refundAmount)
    .setPaymentMethod(PaymentMethodInfo(PaymentCategory.CARD))
    .build()
```

## Best Practices

### Connection State Monitoring

Monitor device connection status to ensure payment functionality is available.

```kotlin
class MainActivity : AppCompatActivity() {
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        TaplinkSDK.setConnectionListener(object : ConnectionListener {
            override fun onConnected(deviceId: String, taproVersion: String) {
                runOnUiThread {
                    updateConnectionStatus("Connected to Tapro $taproVersion")
                    enablePaymentButtons(true)
                }
            }
            
            override fun onDisconnected(reason: String) {
                runOnUiThread {
                    updateConnectionStatus("Disconnected: $reason")
                    enablePaymentButtons(false)
                }
            }
            
            override fun onError(error: ConnectionError) {
                runOnUiThread {
                    updateConnectionStatus("Connection error: ${error.message}")
                }
            }
        })
    }
    
    override fun onDestroy() {
        TaplinkSDK.disconnect()
        TaplinkSDK.removeConnectionListener()
        super.onDestroy()
    }
}
```

### Timeout Handling

Implement polling query mechanism for timeout scenarios.

```kotlin
private fun handleTimeout(transactionRequestId: String) {
    queryTransactionWithPolling(transactionRequestId) { result ->
        when {
            result.isSuccess() -> handleSuccess(result)
            result.isFailed() -> handleFailure(result)
            else -> reconcileOriginalTransaction(transactionRequestId)
        }
    }
}

private fun queryTransactionWithPolling(
    transactionRequestId: String,
    attempt: Int = 1,
    callback: (PaymentResult) -> Unit
) {
    if (attempt > 12) {
        // Exceeded 12 attempts (60 seconds)
        showDialog("Transaction status unknown", 
            "Please contact support. Transaction Request ID: $transactionRequestId")
        return
    }
    
    val query = QueryRequest().setTransactionRequestId(transactionRequestId)
    val client = TaplinkSDK.getClient()
    
    client.query(query, object : PaymentCallbackAdapter() {
        override fun onSuccess(result: PaymentResult) {
            if (result.isProcessing()) {
                // Continue polling after 5 seconds
                Handler(Looper.getMainLooper()).postDelayed({
                    queryTransactionWithPolling(transactionRequestId, attempt + 1, callback)
                }, 5000)
            } else {
                callback(result)
            }
        }
        
        override fun onFailure(error: PaymentError) {
            runOnUiThread { showErrorMessage("Query failed: ${error.message}") }
        }
    })
}
```

### Progress Event Handling

Provide friendly user feedback to enhance user experience.

```kotlin
override fun onProgress(event: PaymentEvent) {
    runOnUiThread {
        when (event) {
            is PaymentEvent.SurchargeRemovalResolved -> dismissSurchargePrompt()
            else -> updateProgressUI(event.eventMsg)
        }
    }
}
```

## Receipt Data (receiptJson)

`PaymentResult.receiptJson` is returned in every completed transaction response, containing all receipt fields needed to compose a printed receipt. Integrators can use this data as needed — for self-printing, digital receipts, or record-keeping.

> **Key points:**
> - `receiptJson` is returned for ALL completed transactions regardless of `printReceipt` setting
> - When `printReceipt = NONE`, Tapro does not print — use `receiptJson` to self-print
> - When `printReceipt = MERCHANT/CUSTOMER/BOTH`, Tapro prints AND returns `receiptJson`
> - Merchant header (name and address) is NOT included — integrators manage their own merchant info
> - Tip Section UI layout fields are NOT included — only confirmed `tipAmount` is returned when tip > $0
> - All amounts are pre-formatted with currency symbol (e.g., `"$7.90"`) — print as-is

### Quick Start

```kotlin
// receiptJson is always returned; use PrintReceipt.NONE if you want to self-print
val request = SaleRequest.builder()
    .setReferenceOrderId("ORD-001")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(AmountInfo.of(790L, "USD"))
    .setPrintReceipt(PrintReceipt.NONE)  // Optional: suppress Tapro printing
    .build()

TaplinkSDK.getClient().sale(request, object : PaymentCallback {
    override fun onSuccess(result: PaymentResult) {
        if (result.isSuccess()) {
            result.receiptJson?.let { json ->
                val rawJson = JSONObject(json)
                // Handle nameValuePairs wrapper (Gson serialization artifact)
                val receipt = if (rawJson.has("nameValuePairs")) {
                    rawJson.getJSONObject("nameValuePairs")
                } else {
                    rawJson
                }

                // ★ Card Network Required (must print for EMV transactions)
                val aid = receipt.optString("aid")           // "A000000025010402"
                val appName = receipt.optString("appName")   // "AMERICANEXPRESS"
                val cardNumber = receipt.optString("cardNumber")  // "**** 1007"
                val totalAmount = receipt.optString("totalAmount") // "$7.90"
                val authCode = receipt.optString("authCode")       // "TAS394"
                val cvm = receipt.optString("verify")              // "Not Authenticated"

                // Transaction info
                val txnType = receipt.optString("txnType")     // "Credit Sale"
                val date = receipt.optString("transData")       // "05/22/2026"
                val time = receipt.optString("transTime")       // "03:41:51"

                printToMyPrinter(receipt)
            }
        }
    }
    override fun onProgress(event: PaymentEvent) { }
    override fun onFailure(error: PaymentError) { }
})
```

### Field Reference

#### Transaction Fields

| JSON Key | Description | Compliance |
|----------|-------------|:----------:|
| `result_msg` | Transaction result ("SUCCESS", "DECLINED") | — |
| `txnId` | Transaction sequence number | — |
| `txnType` | Transaction type ("Credit Sale", "Debit Refund") | Recommended |
| `transData` | Date (MM/DD/YYYY) | ★ Required |
| `transTime` | Time (HH:MM:SS) | ★ Required |

#### Card Fields

| JSON Key | Description | Compliance |
|----------|-------------|:----------:|
| `cardNumber` | Masked PAN, last 4 only ("**** 1007") | ★ Required |
| `payMethodId` | Card brand ("VISA", "MASTERCARD", "AMEX") | Recommended |
| `entryMode` | Entry mode (CONTACT, CONTACTLESS, SWIPE, MANUAL) | Recommended |
| `cardholder` | Cardholder name (from chip, may be empty) | Optional |

#### Authorization Fields

| JSON Key | Description | Compliance |
|----------|-------------|:----------:|
| `authCode` | Authorization code from issuer | ★ Required |
| `orderId` | Transaction ID | — |
| `keyOrderId` | Merchant reference order ID | — |
| `terminalReqId` | Terminal request ID | — |
| `rrn` | Retrieval Reference Number | Optional |

#### Amount Fields (pre-formatted, print as-is)

| JSON Key | Description | Compliance |
|----------|-------------|:----------:|
| `orderAmount` | Order/subtotal amount ("$7.90") | — |
| `taxAmount` | Tax amount | — |
| `tipAmount` | Tip amount (only when tip > $0) | — |
| `surchargeAmount` | Surcharge amount | — |
| `cashbackAmount` | Cashback amount | — |
| `customFeeAmount` | Custom service fee | — |
| `customFeeName` | Custom fee label | — |
| `cashDiscountAmount` | Cash discount | — |
| `totalAmount` | Total transaction amount | ★ Required |

#### EMV Chip Data (CONTACT/CONTACTLESS only)

| JSON Key | Description | EMV Tag | Compliance |
|----------|-------------|:-------:|:----------:|
| `aid` | Application Identifier (AID) | 9F06 | ★ **Required** |
| `appName` | Application Preferred Name | 50/9F12 | ★ **Required** |
| `tvr` | Terminal Verification Results | 95 | Recommended |
| `tsi` | Transaction Status Information | 9B | Recommended |
| `atc` | Application Transaction Counter | 9F36 | Optional |
| `ARQC` | Application Cryptogram | 9F26 | Optional |

> ⚠️ EMV fields only present for chip (CONTACT) and tap (CONTACTLESS) transactions. Not available for SWIPE or MANUAL.

#### Verification & Print Control

| JSON Key | Type | Description | Compliance |
|----------|------|-------------|:----------:|
| `verify` | String | CVM result ("PIN Verified", "Signature", "Not Authenticated") | ★ Required |
| `printSignatureLine` | Boolean | Whether signature line should be printed | — |
| `signature` | String | Electronic signature (Base64) | — |
| `printCopy` | String | Copy type (Merchant/Customer/empty) | — |
| `qrcode` | String | QR code data for receipt lookup | — |

### US Compliance Summary

For EMV transactions, Visa and Mastercard **require** these fields on the receipt:

| Required Field | JSON Key | Regulatory Basis |
|----------------|----------|------------------|
| Application Identifier | `aid` | Visa Core Rules; MC SRP 5.7.1 |
| Application Name | `appName` | Visa Core Rules; MC SRP 5.7.1 |
| Masked Card Number | `cardNumber` | PCI DSS Requirement 3.3 |
| Total Amount | `totalAmount` | All card networks |
| Authorization Code | `authCode` | All card networks |
| Date / Time | `transData` / `transTime` | All card networks |
| CVM Result | `verify` | EMVCo Book 4 |

### Minimum Compliant Receipt Layout

```
[MERCHANT NAME - integrator managed]
[MERCHANT ADDRESS - integrator managed]
─────────────────────────────────────
Date: 05/22/2026    Time: 03:41:51
Type: Credit Sale
Card: **** 1007     Brand: AMEX
Entry: CONTACTLESS

Amount:         $7.90
Auth Code:      TAS394

AID: A000000025010402          ★
App: AMERICANEXPRESS           ★

CVM: Not Authenticated

[Signature line if printSignatureLine=true]
─────────────────────────────────────
```

---

## API Reference

> For detailed request/response field tables and complete callback reference, see **[API-REFERENCE.md](./API-REFERENCE.md)**.

### TaplinkSDK

Main SDK class providing core functionality.

```kotlin
// Initialize SDK
TaplinkSDK.init(context: Context, config: TaplinkConfig)

// Connection management
TaplinkSDK.connect(config: ConnectionConfig?, listener: ConnectionListener)
TaplinkSDK.disconnect()
TaplinkSDK.isConnected(): Boolean

// LAN address acquisition (return host/port, do NOT connect) — since v1.0.8
TaplinkSDK.discoverLanServices(listener: DiscoveryListener)   // mDNS discover-only
TaplinkSDK.scanLanQrCode(listener: DiscoveryListener)         // QR scan-only

// LAN discover/scan AND connect in one step — since v1.0.8
TaplinkSDK.autoDiscoverAndConnect(listener: ConnectionListener)
TaplinkSDK.scanAndConnect(listener: ConnectionListener)

// Device information
TaplinkSDK.getConnectedDeviceId(): String?
TaplinkSDK.getConnectionMode(): String?
TaplinkSDK.getTaproVersion(): String?

// Get transaction client
TaplinkSDK.getClient(): TaplinkClient

// Read-only terminal information query — since v1.0.9
TaplinkSDK.getTerminalInfo(callback: TerminalInfoCallback)

// Optional customer-facing display control after a non-Sub-Screen connection
TaplinkSDK.openUsbScreenPlayer(callback: PaymentCallback)

// SDK version
TaplinkSDK.getVersion(): String
```

### TaplinkClient

Transaction client class for executing payment operations.

```kotlin
val client = TaplinkSDK.getClient()

// Transaction methods
client.sale(request: SaleRequest, callback: PaymentCallback)
client.refund(request: RefundRequest, callback: PaymentCallback)
client.void(request: VoidRequest, callback: PaymentCallback)
client.abort(request: AbortRequest, callback: PaymentCallback)
client.auth(request: AuthRequest, callback: PaymentCallback)
client.postAuth(request: PostAuthRequest, callback: PaymentCallback)
client.incrementalAuth(request: IncrementalAuthRequest, callback: PaymentCallback)
client.tipAdjust(request: TipAdjustRequest, callback: PaymentCallback)
client.batchClose(request: BatchCloseRequest, callback: PaymentCallback)

// Query method
client.query(request: QueryRequest, callback: PaymentCallback)

// Read-only terminal information query — since v1.0.9
client.getTerminalInfo(callback: TerminalInfoCallback)
```

## Terminal Information Query

*Available since v1.0.9.* `getTerminalInfo()` is a read-only control action for the single Tapro device selected by the current connection configuration. It is not a cloud merchant lookup or terminal-list query, does not create a transaction, and does not require a `transactionRequestId`.

If the SDK is disconnected, it automatically establishes the configured connection before querying. The result is delivered through `TerminalInfoCallback`, not `PaymentCallback`; callbacks may run on a background thread.

```kotlin
TaplinkSDK.getTerminalInfo(object : TerminalInfoCallback {
    override fun onSuccess(info: TerminalInfo) {
        val merchantId = info.merchantId
        val dbaName = info.dbaName
        val mids = info.midList
        val terminal = info.terminal // sn, vendor, model, tidList
    }

    override fun onFailure(error: PaymentError) {
        // Handle the actual error code and message returned by Tapro.
    }
})
```

## Store-and-Forward (SAF)

SAF requires Tapro v1.0.6 or later on the payment terminal.

SAF control calls require an active terminal connection and never switch terminals implicitly.
Only `SALE` supports `safMode` on `SaleRequest` or `PaymentRequest`. Amounts use integer minor units.

| Sale on Tapro v1.0.6 | Behavior |
| --- | --- |
| Offline mode disabled | The terminal processes the Sale online regardless of `safMode`. |
| Offline mode enabled, `safMode` omitted or `ONLINE_ONLY` | The Sale stays online even if the online attempt fails. |
| Offline mode enabled, `OFFLINE_ONLY` | The terminal checks security conditions and limits before accepting locally. |

Tapro v1.0.6 does not trigger `PaymentCallback.onOfflineAcceptanceRequired` for Sale. If a terminal requests confirmation, respond once before `info.timeoutSeconds` expires. Omitting the override leaves the decision to the terminal policy.

Enable Offline mode and check the terminal limits before running this example.

```kotlin
val client = TaplinkSDK.getClient()
val sale = SaleRequest.builder()
    .setReferenceOrderId("ORDER-1001")
    .setTransactionRequestId(java.util.UUID.randomUUID().toString().replace("-", ""))
    .setAmount(AmountInfo(BigDecimal("1250"), "USD"))
    .setSafMode(SafMode.OFFLINE_ONLY)
    .build()

client.sale(sale, object : PaymentCallbackAdapter() {
    override fun onSuccess(result: PaymentResult) {
        if (result.safStatus == SafStatus.APPROVED && result.transactionStatus == null) {
            // Local acceptance only. Reconcile by original ID after upload.
            recordLocalAcceptance(result)
        } else {
            when {
                result.isSuccess() -> recordApproval(result)
                result.isProcessing() -> pollForFinalStatus(result)
                result.isFailed() -> recordFailure(result)
                else -> reconcileOriginalTransaction(sale.transactionRequestId)
            }
        }
    }

    override fun onFailure(error: PaymentError) {
        if (error.code == "306") reconcileOriginalTransaction(sale.transactionRequestId)
        else handleError(error)
    }
})
```

`getOfflineMode` / `setOfflineMode`, `getSafConfig` /
`saveSafConfig`, `getSafUploadMode` / `setSafUploadMode`, `listSafPending`,
`listSafTransactions`, `uploadSafTransaction`, `startSafUploadAll`, and
`getSafUploadTask` are available from `TaplinkClient`. Call `registerSafResultCallback` with a `SafResultCallback` for
one `onFinalResult(PaymentResult)` notification per original transaction ID. Single upload
returns its own `PaymentResult` callback. Use query/task APIs after disconnection or timeout.
Missing interface fields remain `null`. `safStatus` is `APPROVED` for local acceptance or
`VOIDED` for confirmed local void. Query by original ID checks retained local records first.
Final success or failure removes the local record after preserving its result. The pending
list has six fields and backend history uses `PaymentResult`. Task progress has eight fields,
including `items: List<PaymentResult>` and operation `errors`.
Tapro attempts local-void cleanup before an eligible batch close and continues settlement
when cleanup fails. The full field contract is in [API Reference](./API-REFERENCE.md#result-contract).

Final-result deduplication retains one original transaction ID in memory for each delivered
result during an active terminal subscription. Its memory use grows with that subscription's
transaction count. Removing every listener for that terminal or retiring the session releases
the retained IDs. Call `removeSafResultCallback()` when the
listener's lifecycle ends, together with the application's normal connection cleanup.

## Version Information

- **Current version**: [1.1.1](RELEASE-NOTES.md#v111)

### Changelog

#### v1.1.1

- Added [SAF](#store-and-forward-saf), result-page control, signature Skip control, Sale tip adjustment, and percentage surcharges with debit-card confirmation.
- Updated terminal readiness checks, USB detach handling, LAN takeover, and connection callback delivery.
- Review the [migration checklist](RELEASE-NOTES.md#migrating-from-v110) for request IDs, SDK version reporting, nullable amounts, and model compatibility.

#### v1.1.0

- Added the timeout setter and improved LAN recovery. Fluent setters update the receiver. Use `copy()` when you need independent values.
- **Fixed — terminal info errors**: the SDK no longer infers `GET_TERMINAL_INFO` support from a Tapro version or rewrites Tapro errors as synthetic `352`; the actual error code and message are preserved.

#### v1.0.10
- **Breaking — explicit connection selection**: removed `CrossDeviceStrategy.AUTO`, `CableProtocol.AUTO`, and `ConnectionConfig.setAutoPriority(...)`. Select `LAN` or `CABLE` explicitly; Cable also requires `USB_VSP`, `RS232`, or `USB_AOA`.
- **Fixed — Android 7 compatibility**: removed Jackson from the SDK runtime, fixing `BootstrapMethodError` during initialization on API 24/25. Existing caches and legacy/new `bizData` wire representations remain compatible.
- **Improved — connection recovery**: hardened LAN endpoint-change recovery, bounded mDNS resolve retries, VSP reconnect-after-unplug, stale connection-state recovery, and repeated SDK initialization cleanup.

#### v1.0.9
- **New — Integration modes**: `ConnectionMode.ON_DEVICE` for a business app and Tapro on the same terminal, and `ConnectionMode.CROSS_DEVICE` for a separate Tapro PIN Pad. Use `CrossDeviceStrategy.LAN`, `CABLE`, or `AUTO` to choose the Cross-Device channel.
- **New — Automatic channel failover**: `CrossDeviceStrategy.AUTO` tries LAN and Cable in priority order and re-routes only after the active channel drops. It never tears down a healthy connection or an in-flight transaction.
- **New — Sub-Screen mode**: `ConnectionConfig.createSubScreenMode()` combines a USB VSP connection with mandatory customer-facing screen activation. Error `351` means the screen player could not be opened.
- **New — Terminal information query**: `TaplinkSDK.getTerminalInfo(TerminalInfoCallback)` and `TaplinkClient.getTerminalInfo(TerminalInfoCallback)` return the merchant and terminal information for the one Tapro selected by the current connection configuration.
- **Improved — LAN and Cable reliability**: faster dead-link detection, cable plug-and-play, mDNS stability, and safer reconnect behavior.
- **No breaking changes**: the classic `APP_TO_APP`, `LAN`, and `CABLE` APIs remain available for backward compatibility. New integrations should prefer the v1.0.9 integration-mode API.

#### v1.0.8
- **New — LAN service discovery**: `TaplinkSDK.discoverLanServices(DiscoveryListener)` runs a one-shot mDNS (`_taplink._tcp`) discovery and returns the resolved `host`/`port` list **without connecting**.
- **New — LAN QR scan**: `TaplinkSDK.scanLanQrCode(DiscoveryListener)` opens the built-in camera scanner, reads a `lan://host/port` QR code, and returns the address **without connecting**. Lets the app auto-fill its address fields and then connect via the standard LAN flow.
- **New — one-call variants**: `TaplinkSDK.autoDiscoverAndConnect(ConnectionListener)` and `TaplinkSDK.scanAndConnect(ConnectionListener)` discover/scan and connect in a single step.
- Added `DiscoveredService(name, host, port)` model and `DiscoveryListener` callback.
- Added discovery/scan error codes `E501`–`E506` (see LAN Address Acquisition section).
- QR scan requires the host app to add CameraX (1.3.4) + ZXing (3.5.3) dependencies; mDNS discovery needs no extra dependency.

#### v1.0.7
- **Breaking change**: Declined transactions are now delivered via `onSuccess(result)` with `result.isFailed() == true`. In v1.0.6 and earlier they were routed to `onFailure(PaymentError)`.
- `PaymentResult.toPaymentError()` added as a migration convenience bridge.
- `CANCELLED` transaction status removed; cancelled/aborted transactions are reported as `FAILED`.

#### v1.0.6 and earlier
- Declined transactions routed to `onFailure(PaymentError)`.

---

### Migrating from v1.0.6

The callback routing changed in v1.0.7. Here is a before/after comparison:

**Before (v1.0.6 and earlier)**

```kotlin
client.sale(request, object : PaymentCallback {
    override fun onSuccess(result: PaymentResult) {
        // Only called for approved transactions
        showApproved(result)
    }
    override fun onFailure(error: PaymentError) {
        // Called for BOTH declines AND communication errors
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
            result.isFailed()     -> showError(result.toPaymentError())   // reuses legacy error UI
            result.isProcessing() -> startPolling(result)
        }
    }
    override fun onFailure(error: PaymentError) {
        // Only communication errors now
        showError(error.message)
    }
})
```

## Technical Stack

- **Language**: Kotlin 1.7.10
- **Build Tool**: Gradle with Kotlin DSL
- **Android Gradle Plugin**: 8.13.1
- **Min SDK**: Android 7.0 (API 24)
- **Target SDK**: Android API 35
- **Java Version**: Java 11

## Support

For questions or suggestions, please contact:
- Project Repository: https://github.com/sunbay-developer/sunbay-taplink-sdk-android.git
- Technical Support: Contact SUNBAY technical support team

## License

Copyright © SUNBAY. All rights reserved.

---

**Note**: This SDK is for local mode integration only. For server-side cloud mode integration, please use Nexus SDK.
