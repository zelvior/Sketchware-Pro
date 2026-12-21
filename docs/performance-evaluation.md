# Performance Evaluation: Rust/Native Conversion & Optimization Opportunities

**Scope:** evaluate whether performance-critical parts of Sketchware Pro should be
converted to Rust (or similar native tooling) *"without breaking or changing
anything"* — i.e. behavior-identical conversions only — and identify the real
speed/lag/memory wins. This document is an evaluation with a recommendation;
no conversion has been carried out, per the constraint that nothing may break.

Method: static analysis of this repository (build pipeline, editor, code
generation, media handling) plus first-principles cost modeling of Android
Java↔native boundaries. Numbers below are engineering estimates to be confirmed
by profiling before any conversion work starts; the decision framework and the
"go/no-go" table are the deliverable.

## 1. Where time actually goes today

| Area | Nature of work | Dominant cost | Native-convertible? |
|---|---|---|---|
| APK build (`ProjectBuilder` → aapt2, d8/dx, apksigner, zip) | external tools | CPU + I/O in *already-native* binaries | Already native |
| Java compilation of generated code (ECJ) | pure JVM compile | CPU | Technically yes, practically no (huge surface) |
| Code generation (`yq`, block codegen, connectors codegen) | string building + file I/O | I/O | No win (see §3) |
| Project XML/JSON load & save (`XmlDataManager`, Gson) | parse/serialize MBs | CPU + I/O | Maybe (parsing only) |
| Icon browser (10k+ SVG pack) | SVG parse + rasterize | CPU on UI thread | Maybe (SVG raster) |
| Block editor rendering (Canvas/Views) | Android UI | GPU/UI thread | No (Android UI must stay JVM) |
| Credential sealing (`SecureVault`: SHA-256 + AES-GCM + Base64) | crypto | already in native JCE | Already native |
| Agent/AI calls (OkHttp) | network | I/O | No win |

Key observation: the classic "heavy" work — APK assembly, dexing, signing,
crypto — already runs in native code (aapt2/d8/apksigner are native binaries;
JCE crypto is JNI-backed). A Rust rewrite of the *orchestration* around those
tools cannot make them faster.

## 2. Cost of going native on Android

Every call that crosses the Java↔JNI boundary costs roughly 1–10 µs plus
marshalling; for fine-grained calls this easily *exceeds* the work being
offloaded. Native code wins only when a **coarse-grained, compute-heavy kernel**
runs for milliseconds per call with data kept on the native side. Additional
real costs: NDK build complexity per ABI (arm64-v8a/armeabi-v7a/x86_64),
harder debugging, ProGuard/R8 rules for JNI entry points, Play size increase,
and — most importantly here — the *"must not break or change anything"*
constraint, which demands an equivalence test suite that this project does not
currently have.

## 3. Candidate-by-candidate verdict

| Candidate | Est. hot? | Verdict | Why |
|---|---|---|---|
| Build pipeline glue (`ProjectBuilder`, `DexCompiler`, etc.) | only between tool calls | **No-go** | Time lives in native tools already; glue is I/O orchestration |
| ECJ Java compilation | CPU | **No-go** | Whole compiler is JVM; porting is a rewrite, not a conversion |
| Code generators (`yq`, `ConnectorCodegen`, block codegen) | I/O | **No-go** | String building is cheap; file writes dominate and stay I/O either way |
| Project XML parsing (`XmlDataManager`) | load/save bursts | **Maybe, low priority** | A Rust XML parser via one JNI call per file could halve parse time of large projects; serializing back through Java classes erodes the win |
| Icon pack SVG rasterization (icon browser) | UI jank source | **Best candidate** | 10,623 SVGs; rasterize thumbnails in one native batch call, cache to disk. Coarse-grained, pure compute on byte buffers — ideal JNI shape |
| `SecureVault` crypto | tiny | **Already native** | JCE AES-GCM/SHA-256 are JNI to OpenSSL/BoringSSL |
| Gson serialization of big state | bursts | **Maybe** | Replacing Gson with a native serializer changes edge-case behavior (custom adapters) — conflicts with "no behavior change" |
| Block editor / views / Markwon | UI thread | **No-go** | Android UI must live in JVM |

## 4. Recommendation

**Do not convert the app broadly to Rust.** The build pipeline and crypto are
already native; the editor is an Android-UI workload where native code cannot
help; a broad conversion would violate the "nothing may change" constraint
since no equivalence test suite exists today.

**Do this instead, in risk order:**

1. **Profile first.** Add lightweight timing (Trace/Perfetto sections) around
   project open, build start/end, and icon grid scroll, then collect real
   numbers on a low-end device. All later steps are gated on those numbers.
2. **Targeted native kernel — icon thumbnail rasterization** (the one
   conversion that fits the JNI sweet spot). Ship behind a feature flag with a
   Java fallback; A/B compare identical pixel output before enabling by default.
3. **Low-risk JVM wins (likely larger than any conversion):**
   - cache icon thumbnails on disk instead of re-rasterizing per scroll;
   - lazy-load project XML/JSON (parse on first access, not at open);
   - reuse compiled templates and string builders in the code generators;
   - avoid redundant re-parses in the logic editor when switching blocks.
4. **If profiling still shows a CPU kernel after (3)** (likely: XML parse of
   very large projects), convert exactly that kernel to Rust behind one JNI
   call per file, keep the Java data model, and gate it behind the same
   fallback pattern as (2).

Success criteria for any future conversion: byte-identical outputs (codegen,
saved project files), identical UI behavior, and a measured ≥30% improvement
of the targeted path on a low-end device — otherwise it does not ship.
