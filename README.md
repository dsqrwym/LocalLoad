# LocalLoad

A cross-platform local HTTP load-testing tool built with **Kotlin Multiplatform** and **Compose Multiplatform** (pure **Compose Fluent UI**).

LocalLoad gives you an `autocannon` / `oha`-style workflow with a desktop-first Fluent interface: fast local benchmarking, real-time throughput and latency charts, exact `HdrHistogram` percentile distributions, local history persistence, and side-by-side **Baseline vs Current** regression diffs.

---

## Platform Support & Engine Matrix

**Desktop (Windows / macOS / Linux)** is the primary target. Other platforms share the same Kotlin Multiplatform architecture and declare exact capabilities transparently through `EngineCapabilities`.

| Platform | Engine | Key Capabilities & Honest Boundaries |
|---|---|---|
| **Desktop (JVM)** | **Netty 4** (`Epoll` / `KQueue` / `NIO` auto-select) | Full control: exact concurrency, HTTP/1.1 & HTTP/2 (ALPN & h2c), optional pipelining / max streams, configurable `ioThreads`, Keep-Alive, compression, redirects (HTTP/1.1), insecure TLS toggle, Wire + Body byte counts |
| **Android** | **Netty 4** (`NioEventLoopGroup` + system SSL) | Shares `nettyMain` with Desktop; same capability matrix over NIO transport |
| **iOS** | **Darwin `NSURLSession`** | Keep-Alive, compression control, Wire + Body byte counts via `NSURLSessionTaskMetrics`; HTTP version is managed by the OS |
| **Web (WasmJS / JS)** | **Browser native `fetch`** (`kotlinx-browser`) | Streams and discards response bodies for Body byte counts; clearly surfaces browser CORS, per-origin connection limits, forbidden headers, and missing raw Wire byte counts |

---

## Features

- **Load Modes**:
  - **Closed-Loop** — fixed concurrent workers continuously issuing requests (like `autocannon -c N -p P`).
  - **Open-Loop** — **Constant**, **Ramp**, and **Step** RPS schedules using monotonic nanosecond pacing and **Coordinated Omission** correction (`recordValueWithExpectedInterval`).
- **Protocols & Options**:
  - HTTP/1.1 (with optional pipelining in Closed-Loop + Keep-Alive), HTTP/2 (multiplexed concurrent streams over ALPN or h2c), and Auto (ALPN on HTTPS, HTTP/1.1 on plain HTTP).
  - Context-aware UI: hides inapplicable options (e.g. request body on `GET`/`HEAD`/`OPTIONS`, Keep-Alive on HTTP/2, insecure TLS on plain `http://` without redirects) and explains unsupported combinations.
  - Configurable Netty EventLoop `ioThreads` (`0` = auto) for hyper-threaded hosts or co-located servers.
  - Warmup duration, stop by duration or total requests, custom headers/body, connect/request timeouts, auto-stop on error rate threshold.
- **Metrics & Reporting**:
  - **TTLB** latency measured with monotonic clocks and lock-free `HdrHistogram-Kotlin` double-buffered `Recorder`.
  - Dual byte accounting: **Wire Bytes** (raw headers + payload, matching `autocannon`) and **Body Bytes** (decoded payload).
  - Transport and timeout failures count strictly toward error totals and error categories (`RequestErrorKind`), never polluting HTTP latency histograms or `Req/Sec`.
  - Immediate `autocannon`-style Unicode result table on completion, plus interactive **KoalaPlot** live throughput/latency curves and percentile charts.
  - Export **`.hgrm`**, **CSV**, and **JSON** (with compressed HdrHistogram V2 Base64 payloads) and import JSON reports for sharing.
- **History, Presets & Compare**:
  - Automatic local persistence of runs, saved request presets, theme (System / Light / Dark), and language (**English**, **中文**, **Español**).
  - Side-by-side **Baseline vs Current Diff** comparing RPS, average/P50/P95/P99 latency, Wire/Body bandwidth, error rate, and overlaid percentile curves.

---

## Project Structure

```text
LocalLoad/
├── engine/        # Pure KMP load-testing core (explicitApi(), zero Compose/UI/serialization deps)
│   └── src/
│       ├── commonMain/   # Public contracts, SpecValidator, LoadTestSession, MetricsEngine, Diff, Exporter
│       ├── nettyMain/    # Shared Netty 4 driver (HTTP/1.1, HTTP/2, ALPN, WireByteCountingHandler)
│       ├── jvmMain/      # Epoll / KQueue / NIO transport selection
│       ├── androidMain/  # NIO + system JDK SSL transport
│       ├── iosMain/      # Darwin NSURLSession driver
│       └── webMain/      # Browser fetch driver via kotlinx-browser
├── shared/        # Compose Multiplatform + Compose Fluent UI, KoalaPlot charts, ViewModel, JSON storage, i18n
├── desktopApp/    # Desktop JVM entry point (Compose Desktop, bundled JDK 25 LTS + AOT + ZGC)
├── androidApp/    # Android entry point
├── iosApp/        # iOS Swift shell wrapping shared Compose UI
└── webApp/        # Web (WasmJS & JS) entry point
```

---

## Prerequisites

- **JDK 25 LTS** (for Desktop release packaging with Project Leyden `AotMode.AotPrebuild` and Generational ZGC; `:engine`, `:shared`, and `:androidApp` continue targeting `JVM_21` bytecode so Android D8/R8, iOS, and Web remain unaffected)
- **Gradle Wrapper** included (`./gradlew` / `gradlew.bat`)
- Optional: Xcode on macOS for `:iosApp`, Android SDK/Emulator for `:androidApp`, Chrome for Web browser tests

---

## Common Commands

### Run Apps

- **Desktop**:
  - Standard run: `./gradlew :desktopApp:run`
  - Hot reload: `./gradlew :desktopApp:hotRun --auto`
  - Release distributable (JDK 25 LTS + AOT cache `app.aot` + tuned Generational ZGC): `./gradlew :desktopApp:createReleaseDistributable`
  - Release installer for current OS: `./gradlew :desktopApp:packageReleaseDistributionForCurrentOS`
  - Optional JDK override: add `-Plocalload.desktopJavaHome=/path/to/jdk-25`
- **Android**:
  - Build debug APK: `./gradlew :androidApp:assembleDebug`
- **Web**:
  - WasmJS (recommended): `./gradlew :webApp:wasmJsBrowserDevelopmentRun`
  - JS fallback: `./gradlew :webApp:jsBrowserDevelopmentRun`
- **iOS**: open `iosApp/` in Xcode and run the app target.

### Run Tests & Benchmarks

```bash
# Engine & shared unit/integration tests
./gradlew :engine:jvmTest :engine:testAndroidHostTest :shared:jvmTest :shared:testAndroidHostTest

# Web browser tests (headless Chrome)
./gradlew :engine:jsBrowserTest :engine:wasmJsBrowserTest

# Loopback benchmark suite (default G1GC)
./gradlew :engine:jvmTest --tests "org.dsqrwym.localload.engine.NettyLoopbackBenchmarkTest" --rerun-tasks --info

# Loopback benchmark with Generational ZGC
./gradlew :engine:jvmTest --tests "org.dsqrwym.localload.engine.NettyLoopbackBenchmarkTest" "-Plocalload.testGc=zgc-tuned" --rerun-tasks --info
```

---

## Design Principles

1. **Validate on Write, Trust on Hot Path** — `SpecValidator` strictly validates and normalizes URLs, headers, limits, and rate schedules once before a session starts. Drivers consume trusted `PreparedRequestSpec` instances without redundant parsing or allocations.
2. **Lock-Free Hot Path** — per-connection EventLoop affinity, pre-encoded request `ByteBuf` templates, zero-copy response body discard, fixed-size atomic status/error arrays, and `HdrHistogram` double-buffered recording.
3. **Honest Platform Capabilities** — unsupported platform features are explicitly disabled via `EngineCapabilities` and explained in the UI rather than silently ignored or faked.
4. **Raw Numerics in Core, Formatting at the Boundary** — `:engine` deals exclusively in raw units (`latencyNs`, `durationMs`, `bytesRead`, `targetRps`); human-readable formatting and localization live in `:shared`.

---

## License

- Source code is licensed under the [MIT License](LICENSE).
- Bundles **JetBrains Mono Regular** (`jetbrains_mono_regular.ttf`), licensed under the **SIL Open Font License 1.1**, for consistent cross-platform monospace report rendering (including Web WasmJS / JS).
