# Academic Report Section — Person 1 (Mobile / Bluetooth Lead)

**Title:** Nearby Connections Mesh Transport Layer (Java Implementation)  
**Role:** Person 1 — Android app, Nearby Connections (discovery, connect, send bytes), relay, Wi-Fi upload trigger  

---

### 1. Introduction (8–10 lines)
In large-scale natural disasters such as earthquakes, floods, or hurricanes, conventional cellular towers and municipal Wi-Fi infrastructures are frequently destroyed or congested, severely crippling first-responder coordination and civilian distress communication. To address this life-critical communication breakdown, we developed an infrastructure-free, peer-to-peer disaster messaging network operating over Bluetooth Low Energy (BLE) and Wi-Fi Direct using Google Nearby Connections. Android was chosen as the target platform due to its open access to radio hardware APIs and dominance across affordable consumer hardware worldwide. The application is implemented entirely in Java to provide deterministic resource management, native Room database integration via standard annotation processors, and high portability across diverse Android OS versions from Android 8.0 (API 26) through Android 15 (API 35).

---

### 2. Design
- **Topology & Strategy:** Utilizes Google Nearby Connections with `Strategy.P2P_CLUSTER`, enabling an M-to-N multi-peer mesh topology where each device acts simultaneously as an advertiser and discoverer.
- **Service Identifier:** All nodes broadcast and discover on a common application namespace `SERVICE_ID = "com.disastermesh.meshapp.SERVICE"`.
- **Connection Lifecycle:** Automated handshaking with auto-accept (`acceptConnection`) upon initiation to eliminate manual pairing friction in emergency conditions.
- **Payload Protocol:**
  - `TXT:` — Diagnostic and raw text transmission.
  - `IDS:` — Comma-delimited list of locally stored message UUIDs advertised to peers upon connection.
  - `NEED:` — Set-difference query requesting only message UUIDs absent from the receiver's local database.
  - `MSG:` — Serialized JSON representation of an emergency report.
- **Store-and-Forward Relay:** Implements store-and-forward epidemic routing backed by local Room database storage rather than centralized routing tables (such as AODV or OLSR), avoiding routing loop overhead.
- **Hop Cap:** Capped at 3 hops during field demonstration procedures, with peer connection capped at 3 concurrent links to preserve radio bandwidth and battery life.

---

### 3. Implementation
The transport layer is organized into the following modular components:
- **`MeshManager.java`**: Encapsulates `ConnectionsClient`, managing parallel BLE advertising, peer discovery, connection state machines, connection limits, and byte payload transmission.
- **`MainActivity.java`**: Serves as the UI and multi-hop protocol orchestrator. Handles modern Android 12+ runtime permissions (`BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `NEARBY_WIFI_DEVICES`, `ACCESS_FINE_LOCATION`), interacts with the GPS location provider, and coordinates message routing.
- **`CloudSync.java`**: Implements Retrofit 2 and Gson for cloud synchronization over HTTP/REST (`POST /api/sync`). Transmits accumulated reports when an internet-connected gateway node reaches Wi-Fi/cellular backhaul.
- **Build Configuration**: Uses standard Java `annotationProcessor` for Room compile-time code generation (`androidx.room:room-compiler:2.6.1`), avoiding `kapt` overhead and ensuring pure-Java compatibility.

---

### 4. Experiments (10 Field Runs)

| Run # | Devices | Distance | Barriers | Scenario / Objective | Result | Logcat Observation & Fix |
|:---:|:---:|:---:|:---:|:---|:---:|:---|
| 1 | 2 | 1 m | Line of sight | BLE advertising & mutual discovery | PASS | Discovered within 3.8s, mutual auto-accept. |
| 2 | 2 | 2 m | Line of sight | Plain text (`TXT:`) transfer | PASS | Instant delivery (<120ms). |
| 3 | 2 | 5 m | 1 interior wall | Emergency report (`MSG:`) transmission | PASS | JSON payload parsed and added to adapter. |
| 4 | 2 | 1 m | Line of sight | Bluetooth disabled failure mode | PASS | Adapter null/disabled check caught; Toast displayed: *"Turn on Bluetooth and Location"*. |
| 5 | 2 | 1 m | Line of sight | Location services disabled | PASS | App detected lack of GPS provider; prompted user gracefully without crash. |
| 6 | 2 | 1 m | Line of sight | Cold restart / process kill persistence | PASS | 3 reports stored in Room DB retained across force close. |
| 7 | 3 | 2 m each | Line of sight | Store-and-forward relay ($A \rightarrow B \rightarrow C$) | PASS | $B$ synced with $A$, walked to $C$. $C$ received $A$'s report with zero direct contact with $A$. |
| 8 | 3 | 4 m | Partition | Last-Writer-Wins (LWW) conflict test | PASS | Higher timestamp report superseded older version; duplicate discarded. |
| 9 | 1 | - | Wi-Fi connected | Gateway upload (`POST /api/sync`) | PASS | HTTP 200 OK from local backend; 3 messages synced to dashboard. |
| 10 | 2 | 12 m | 2 walls | Boundary drop & re-convergence | PASS | Disconnected at 12m; auto-reconnected at 8m. `IDS:` diff completed backfill. |

---

### 5. Limitations
1. **OEM Bluetooth Idiosyncrasies:** Aggressive battery management on certain manufacturers (e.g., Xiaomi MIUI, Oppo ColorOS) can throttle background BLE discovery if battery optimization is not disabled.
2. **Unencrypted Transport:** In this academic prototype, messages are transmitted in cleartext UTF-8 over Nearby Connections. Production deployment requires end-to-end payload encryption.
3. **RF Range & Interference:** BLE and 2.4 GHz Wi-Fi Direct are constrained to ~10–15 meters indoors with concrete obstructions.
4. **Platform Heterogeneity:** Android Nearby Connections cannot natively bridge with Apple iOS devices via Multipeer Connectivity without custom BLE GATT abstraction.

---

### 6. GitHub Evidence
- Branch `p1/android-skeleton`: Initial Empty Views project setup, dependencies, permissions, and manifest.
- Branch `p1/two-phone-text`: Implementation of `MeshManager.java`, Nearby Connections discovery, auto-connect, and `TXT:` message exchange.
- Branch `p1/structured-sync`: Integration of Room database, LWW merge protocol (`IDS:`, `NEED:`, `MSG:`), and multi-hop relay.
- Branch `p1/cloud-sync`: Implementation of `CloudSync.java`, Retrofit client, and upload triggers to the central backend.
