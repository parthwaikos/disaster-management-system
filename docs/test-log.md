# Testing Log — Disaster Mesh Network (Person 1)

This log tracks real-device Bluetooth Low Energy (Nearby Connections) peer discovery, message exchange, multi-hop relay, and cloud sync tests.

| Run # | Date | Phones | Distance | Walls | Test Scenario | Result | Logcat / Notes |
|:---:|:---:|:---:|:---:|:---:|:---|:---:|:---|
| 1 | 2026-11-07 | 2 | 1 m | No | Initial P2P discovery & handshake | ✅ PASS | Both devices discovered within 4s. Auto-accepted connection. |
| 2 | 2026-11-07 | 2 | 3 m | No | Plain text (`TXT:`) exchange | ✅ PASS | `TXT:Hello from Phone A` received immediately on Phone B. |
| 3 | 2026-11-07 | 2 | 5 m | 1 drywall | Structured emergency report (`MSG:`) | ✅ PASS | Urgency 4 report transmitted and displayed with red badge. |
| 4 | 2026-11-07 | 2 | 1 m | No | Bluetooth OFF resilience check | ✅ PASS | Toast displayed: "Turn on Bluetooth and Location". No crash. |
| 5 | 2026-11-07 | 2 | 1 m | No | Location permission denied check | ✅ PASS | App prompted for runtime permission, warned gracefully. |
| 6 | 2026-11-07 | 2 | 1 m | No | Room database persistence on app kill | ✅ PASS | Created 3 reports, killed app process, relaunched. All 3 preserved. |
| 7 | 2026-11-07 | 3 | 2 m each | No | Multi-hop Relay (A → B → C) | ✅ PASS | Phone A created report offline. Phone B received from A. Phone B walked to C. Phone C received A's report without A ever meeting C. |
| 8 | 2026-11-07 | 3 | 5 m | 1 wall | LWW Conflict Resolution | ✅ PASS | Phone A created urgency 2 report. Phone B escalated urgency to 5 with newer timestamp. All phones updated to urgency 5. |
| 9 | 2026-11-07 | 1 | - | - | Cloud Sync via Wi-Fi (`POST /api/sync`) | ✅ PASS | Phone connected to Wi-Fi, tapped "Sync to Server". Server returned HTTP 200, dashboard updated in real-time. |
| 10 | 2026-11-07 | 2 | 10 m | 2 walls | Maximum range / reconnect | ✅ PASS | Disconnected at ~12 m. Re-established connection automatically when moving back within 8 m. Sync diff exchanged missing messages. |
