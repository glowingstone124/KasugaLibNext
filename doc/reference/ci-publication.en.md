# CI Builds and Maven Publication

`build-nightly-lattice` builds the publication family from one commit using the nightly channel, verifies it, and uploads it to `https://maven.kycraft.cn/maven/nightly/`. It supports manual dispatch and a daily schedule at 22:13 UTC (06:13 China time); scheduled execution requires the entry workflow to be on the GitHub default branch.

## Nightly update notices

Published nightly builds fetch [Maven metadata](https://maven.kycraft.cn/maven/nightly/cn/kycraft/lattice/lattice/maven-metadata.xml) once in the background at startup. The publisher appends versions in publication order. An update is available when the installed version appears before `latest` in that list, including for builds published on the same day.

Clients and dedicated servers log the result. Each time the player joins a world, the client reuses the startup result and shows the versions and a download link in local chat if an update is available. Follow the link to download the JAR and close the game before replacing the old file. To disable checks, set `versionCheck = false` in `config/fml.toml` and restart.

## Workflows and Artifact Interfaces

The entry is `.github/workflows/build-nightly-lattice.yml`, which calls `reuse-distribution.yml`. Other callers can pass channel, serial, publish and trusted via `workflow_call`; publish and trusted default to false. Native builds and JNI checks both use dynamic matrices: `prepare` computes and restores native caches only on ubuntu, and only missed platforms enter the `reuse-native-build.yml` matrix; after assembly the ubuntu `reuse-jni-cache.yml` restores or creates evidence and only missed platforms enter `reuse-native-check.yml`. Assembly and the gate collect native/JNI artifacts by naming pattern, while consumer evidence and the final distribution still cross jobs through immutable artifact IDs. The client startup matrix is gated by its overall job status.

```mermaid
flowchart LR
    P[Prepare version] --> J[JVM build and offline Maven export]
    P --> N[Build three native platforms in parallel]
    J --> A[Assemble final library and manifest]
    N --> A
    A --> C[Independent Maven consumer]
    A --> I[Final JAR JNI checks on three platforms]
    A --> G[Baseline final-JAR client startup smoke (none)]
    C --> V[Verify all evidence]
    I --> V
    G --> V
    V --> M[Reposilite upload and metadata merge]
    M --> R[Public HTTPS and Maven consumer verification]
```

| Reusable file | Responsibility |
| --- | --- |
| `reuse-prepare.yml` | Read the Gradle policy; freeze commit, version, channel, repository and build ID (short source SHA in nightly/internal versions); compute three native fingerprints on ubuntu, restore hit caches, validate manifests and upload normally named native artifacts, then output the missed-platform matrix |
| `reuse-build-jvm.yml` | Runs three jobs in parallel after `prepare`: `jvm_export` builds and verifies non-external modules, the main release surface and Python regressions and is the sole writer of the temporary file Maven repository; `plugin_test` runs the Gradle plugin composite tests; `external_build` builds the five external integration modules with their full checks and tests. All shards share the same publication plan, cache and mirror configuration and never receive production credentials |
| `reuse-native-build.yml` | Expand from the prepare dynamic matrix; build one Box3D platform with CMake, write a manifest with fingerprint and provenance, save the exact-key cache after success on trusted nightly/internal runs, and require the expected library |
| `reuse-assemble.yml` | Collect the three native matrix artifacts by naming pattern, update JAR checksums and freeze a manifest |
| `reuse-consumer-check.yml` | Resolve library, public inject and plugin markers; compile resources and shaders in a separate fixture |
| `reuse-jni-cache.yml` | After assembly, run on ubuntu to compute three evidence fingerprints, restore and validate unexpired trusted evidence, upload normally named `reused` evidence artifacts, and output the dynamic matrix of platforms needing fresh verification |
| `reuse-native-check.yml` | Run from the jni-cache dynamic matrix; load JNI through the final JAR's production loader, then create, step and destroy a world, saving the exact-key evidence cache after success on trusted nightly/internal runs |
| `reuse-client-startup-check.yml` | In the main distribution chain expands only to the `none` Linux Xvfb/Mesa baseline final-JAR startup smoke; the optional standalone `client-compat-matrix.yml` workflow reuses the same mechanism for `none`, `create`, `iris` and `create-iris`, generating combinations through a covering array without blocking the main publication gate |
| `reuse-verification-gate.yml` | Require consumer evidence to match the same manifest digest, commit and version; keep original checks for fresh JNI evidence; for `reused` evidence recompute the fingerprint from the current aggregate JAR and verify library sha256, trusted provenance and 30-day TTL, plus a non-executing static binary check on ubuntu; write a per-platform fresh/reused receipt |
| `reuse-publish-maven.yml` | Upload fixed files, verify retries, merge metadata and write a publication receipt |
| `reuse-repository-check.yml` | Use public HTTPS without write credentials, compare bytes and compile a Maven consumer again |

The client probe is a separate fixture and is excluded from the library. After reaching the title screen, it verifies the running Lattice context and expected adapters, then reports success through the process exit status. Logs, crash reports and the raw result remain available as diagnostics artifacts. Timeout, premature exit or a missing success result fails that matrix branch. This does not represent full gameplay or every hardware driver.

Each reusable Gradle job has a stable unique job ID (`plan`, `jvm_export`, `plugin_test`, `external_build`, `native_compile`, `jni_probe`, `local_consumer`, `public_consumer`), so `setup-gradle` cache keys no longer collide on the old shared `node` ID. Gradle caches are read-only by default: `setup-lattice` and Render (`render-harness.yml`) restore without saving unless the writer is explicitly authorized. Explicit writes are limited to authorized schedule / cache-warmup runs on the default branch of the upstream repository `LatticeTeam/Lattice` and granted only to `jvm_export` through a dedicated `gradle-cache-write` input on `reuse-distribution.yml`, separate from `trusted` and `publish`; the default branch is read dynamically from the event. Ordinary push (including master), pull requests, ordinary dispatch and the `prepare`, `plugin_test`, `external_build`, native/JNI jobs, `local_consumer`, `public_consumer` and `client_probe` jobs are all read-only. Rollback can force read-only through `gradle-cache-read-only` or by withdrawing the write grant. Each Gradle job using `setup-lattice` records the decision, reason, repository, event, ref, default branch and restored cache volume. Set the nightly manual input `cache-warmup` to authorize the default-branch `jvm_export` writer for that run. The main distribution client matrix keeps only the `none` baseline smoke; the four compatibility combinations moved to the standalone `client-compat-matrix.yml` workflow (manual/weekly/compat path triggers, non-blocking for publication). Presence/absence startup rules for compatibility adapters are covered by pure Java unit tests without starting a real client; future compatibility mods use pairwise/covering-array generation instead of a 2^n Cartesian product; path-based combination selection (`compat_combinations_for_paths`) is unit-tested, and the standalone workflow is triggered by `modules/create/**`, `modules/iris-compat/**` and related paths. Python-only jobs use the lightweight setup path that keeps checkout, Python 3.12 and Gradle wrapper validation without restoring or saving Gradle state. Pull requests remain read-only. In CI, test and validation tasks disable task result reuse (`doNotCacheIf` and `upToDateWhen { false }`) so `FROM-CACHE` can never skip a check, while dependencies, tools and compilation intermediates remain cacheable.

The JVM build uses one Gradle worker and a 2 GiB test heap, exits test processes on OOM and limits each test task to 15 minutes. Create JUnit runtime isolates Loconautics because its persistence listener requires an overworld, which NeoForge ephemeral test servers do not provide. Development runs retain the addon, and all test cases remain enabled.

## Maven Mirror and Transient Download Retries

CI `setup-lattice` copies `.github/ci/maven-mirror.gradle` into the Gradle user home init.d directory. beforeSettings / beforeProject register repository declaration callbacks before settings plugins and buildscript classpaths resolve. The Google Maven Central mirror is inserted immediately before the original Central/Plugin Portal repository, preserving its fallback and the priority of earlier custom repositories. It retains original content/configuration/attribute filters plus its own exclusiveContent exclusions; the wrapper repository descriptor copy API preserves filters declared later without broadening available coordinates. This only affects the CI Gradle user home. `LATTICE_CI_GRADLE_INIT_SCRIPT` also applies it to nested TestKit builds. Python retries at most 3 times with backoff only for explicit dependency resolution/download failure sections with network causes; network words in test or compilation failures never trigger retries.

## Organization Secrets

The nightly entry explicitly maps `KUAYUE_MAVEN_USERNAME` and `KUAYUE_MAVEN_PASSWORD` to the Reposilite token name and secret for HTTP Basic. The reusable call chain forwards these as reposilite-name/token only to publication. Build and test nodes receive no Maven write credentials.

Organization secret access must include the LatticeTeam/Lattice repository. Reposilite routes must cover `cn/kycraft/lattice/`, `lattice/build/` and `builder/lattice/` under the selected repository. The publisher requires rw to verify uploads, without MANAGER privileges.

## Publication Guarantees and Retries

The publisher uploads verified artifact bytes without running Gradle again. The primary coordinate remains `cn.kycraft.lattice:lattice:<full-version>`, with identical Maven and download JAR bytes. No final filename includes the GitHub Run ID or Attempt; POM build IDs are stable for the source SHA, while Run ID/Attempt remain only in CI verification and publication receipts. The server generates the md5, sha1, sha256 and sha512 sidecars for uploaded content, so CI does not treat those generated files as fixed uploads. Generator stays internal; the Gradle implementation and plugin markers are published together.

Identical existing files are reused; different files fail. A 409, connection timeout or gateway error such as Cloudflare 524 requires a download comparison. The server may have stored the body before the response timed out; matching content allows publication to continue. A failed receipt records partial publication; retries use the same plan, bundle and evidence to upload missing files. Failures do not automatically delete published versions. Read-only preflight conflict checks and public verification downloads use up to four concurrent readers; all reads must pass before the original write order or public consumer runs, and conflict or missing-file errors still report in the original path order with unchanged write order, metadata and receipt semantics.

Standard Reposilite PUT has no transaction across publications, so files may be partially visible during upload. After fixed files are complete, the publisher merges maven-metadata.xml and preserves prior versions. An offline index containing only this build must not replace repository history. Publication is serialized per repository group, and this CI should be the sole writer for Lattice coordinates to avoid metadata races across systems. Keep redeployment=false.

## Native and JNI Evidence Caching

The three platforms (`linux-x86_64`, `windows-x86_64`, `macos-aarch64`) share one exact-key caching contract. Native-library caching and JNI verification-evidence caching are independent:

- **Native input fingerprint `native_input_hash`**: computed from the files under `modules/modelling/src/main/native/` that actually participate in compilation (`lattice_box3d_jni.c`, C/H/inl under `box3d/src/**` and `box3d/include/**`, all CMakeLists.txt), platform identity, compile/link configuration (`Release` build type, library name `lattice_box3d`, macOS `CMAKE_OSX_ARCHITECTURES=arm64`, classifier) and `NATIVE_INPUT_SCHEMA=2`, including the actual parameters and task implementation inside the `LATTICE NATIVE CLASSIFIER` / `LATTICE NATIVE BUILD` sections of `modules/modelling/build.gradle`; unrelated edits outside those sections do not invalidate caches. `README.md`, `BOX3D_SOURCES.json` and `box3d/LICENSE` are excluded (they do not change the binary; upstream integrity remains enforced by `verifyBox3DUpstream`). Cache key: `lattice-native-<platform>-v1-<repository-code>-<hash>`, where `<repository-code>` is the full SHA-256 of the normalized (lowercase) repository `owner/name`; the retired alias `KasugaLibGroup/KasugaLibNext` is rejected and legacy keys are neither read nor overwritten.
- **Evidence fingerprint `evidence_fingerprint(platform, bundle_jar)`**: computed from the assembled aggregate JAR's native library bytes for that platform, JNI binding class bytes (`NativeBox3D.class` and `Box3DBackend.class`), probe content under `.github/ci/fixtures/native/**` (ignoring `build`/`.gradle`) and the `VERIFICATION_VERSION` / fingerprint schema constants. Cache key: `lattice-evidence-<platform>-v1-<repository-code>-<fingerprint>`, carrying the same current-repository code; retired aliases and legacy keys are always misses.
- Both caches use exact keys only, with no `restore-keys`; only successful jobs save caches, and exact keys are immutable.
- Windows native and JNI evidence caches are saved on Windows runners and restored by the ubuntu prepare/jni-cache jobs, so those steps explicitly set `actions/cache`'s `enableCrossOsArchive: true` and use a Windows-only `v2` key version (Linux/macOS stay on `v1` without cross-OS mode); both cache families embed the repository cache code between the version and fingerprint, so the first use of the new keys rebuilds cold while legacy keys (including Windows `v1`) count as expired misses and are not modified.

### Trust Boundary and TTL

Only trusted triggers enable cache/artifact reuse: scheduled nightly runs and `workflow_dispatch` on trusted repository branches. The `build.yml` push/PR path passes `trusted: false` explicitly, and `pull_request` is also rejected inside the reusable jobs. Cache reuse is enabled only for `nightly` and `internal` channels; `release` and other formal channels always force fresh native builds and fresh JNI verification. Gradle cache writes have a separate explicit grant independent of `trusted`/`publish`, default to read-only, and apply only to `jvm_export` on authorized schedule/cache-warmup runs on the upstream default branch.

When a dynamic matrix is empty (all platform caches hit), `assemble` and its downstream `consumer`, `jni-cache`, `client`, `jni`, `verification`, `publish` and `repository-check` jobs in `reuse-distribution.yml` use explicit `needs.*.result`-based `if` conditions with `!cancelled()`, so a skipped `native` ancestor no longer triggers GitHub's implicit `success()` and silently skips the whole chain as a false green; real failures or cancellations still block downstream work and publication.
JNI evidence reuse has a 30-day TTL counted from the original fresh verification `verified_at`. Expired, schema/verification_version mismatch, fingerprint mismatch, library sha256 mismatch, untrusted source, missing provenance fields or corrupted cache files are treated as misses and fall back to fresh platform verification. Restored native/evidence caches revalidate the manifest, expected fingerprint and library sha256; invalid entries count as misses. If fresh verification or a build is required but runner queueing fails or is cancelled, the pipeline fails instead of substituting old evidence.


### Cross-run Artifact Fallback

The restore jobs look up the exact cache key first. On a miss or invalid entry, trusted nightly/internal runs can restore by fingerprint from artifacts of successful `build-nightly-lattice.yml` runs on the default branch of the same upstream repository `LatticeTeam/Lattice` (`actions: read`). The implementation performs bounded Actions API candidate queries (up to 8 recent successful runs, with up to 2 pages of 100 artifacts per run) and downloads only by immutable artifact ID. It verifies workflow path, event (schedule/workflow_dispatch), repository IDs, head branch and head SHA, artifact name and embedded run/attempt metadata, producer job success in that attempt, `expired`/`expires_at`, size bound, and the manifest/evidence fingerprint, library sha256 and provenance inside the artifact. Any source mismatch, cross-repository or unreviewed source, failed run, produced-but-failed run, expired artifact, truncation, 403 rate limits, 429, 5xx, network error, missing platform or hash/fingerprint mismatch is treated as a miss and falls back to rebuilding or fresh platform probing without failing the job. Unreviewed cross-repository reads are forbidden.

The three native ZIPs total about 1.46 MB and keep 14-day artifact retention initially; JNI evidence is about 1 KB per platform, and its dedicated evidence artifacts use 35-day retention to cover the 30-day evidence TTL. Evidence still expires by the original `verified_at` 30-day TTL; reuse never resets the original verification time. `restore-summary.json` and step outputs record `cache` / `artifact` / `rebuild` counts and per-platform sources, printed to the job summary. Assembly and verification still select from the normally named artifacts in their own run, including available artifacts from successful jobs in earlier attempts.

### Hits, Dynamic Matrices and Receipt

- The ubuntu `prepare` node computes all three fingerprints and keys once, restores hit native caches, validates `native_input_hash`/`sha256`/provenance, adds `reused: true` plus source run link, commit and verification time, and uploads normally named `native-<run_id>-<run_attempt>-<platform>` artifacts. Only missed platforms enter the dynamic `fromJSON` matrix mapping `linux-x86_64 → ubuntu-24.04`, `windows-x86_64 → windows-2022`, `macos-aarch64 → macos-15`.
- `assemble` verifies each platform manifest's `native_input_hash` equals the current expected value and the dylib sha256 equals the manifest value; it no longer rejects reused libraries using the old `source_sha`/`version` equality rule. Packaging provenance is recorded in the final `manifest.json` `natives` field.
- After assembly, the ubuntu job computes `evidence_fingerprint` and looks up three evidence caches: valid hits emit `reused` evidence JSON (`mode: reused`, `success: true`, `fingerprint`, platform library `sha256`, source run link/commit/time, `source_trusted`, `source_repository`, `verification_version` and schema) uploaded as normally named `jni-evidence-...-<platform>` artifacts without starting platform runners; misses enter the dynamic matrix for fresh verification on the matching system and save the evidence cache after success. Linux, Windows and macOS share the same reuse logic.
- The verification gate keeps `source_sha`/`version`/`bundle_sha256`/`success` checks for fresh evidence. For `reused` evidence it recomputes the fingerprint from the current aggregate JAR and validates the fingerprint, library hash, trusted provenance and 30-day TTL, plus a non-executing static binary check implemented in Python on ubuntu (ELF/Mach-O/PE headers, 64-bit platform architecture and JNI symbol marker (a static, non-executing check)). `verification.json` adds a `native` field marking per-platform `mode` (`fresh`/`reused`), `source_run_url`, `source_commit`, `fingerprint`, `age_seconds` and `verified_at`; publication and repository-check keep consuming this receipt.
- If an entry is still present after the 30-day TTL, the immutable exact key cannot be overwritten, so it is treated as an expired miss and fresh verification runs; fresh results still pass the gate. Native configuration/source changes invalidate native caches; final library bytes, binding or probe changes invalidate JNI evidence.

### Removed Duplicate Pipelines

`build.yml` now keeps only the single `distribution` call (`trusted: false`, covering push and PR); the old `build` three-platform matrix and `package-universal` job were removed. Their aggregate-JAR validation capability (structure, version, rendering classes, shaders, three-platform natives and platform patterns) moved into the reusable `check_jar`. `render-harness.yml`'s `portable-harness-build` moved from a Windows/macOS matrix to ubuntu only (it only compiles entry points and runs logic tests without host-OS dependence); `mesa-regression` remains.


## Selective Verification Shadow Mode

`pipeline.py select` reads the GitHub event, Git objects and in-repository rules and produces a `full` / `scoped` / `docs` mode with selected tasks/matrices and trigger rules. Pull requests use event `base.sha`/`head.sha` and the diff from `merge-base` to head; pushes use `before`/`after` with an ancestor check. Rename/copy both sides and deletions enter the path set. Zero SHAs, ref creation/deletion, tags, force pushes (non-ancestor history), merge queue, release, ordinary dispatch, empty diffs, diff failures, unknown paths, cross-subsystem/multi-module changes, and selector/rule/workflow/fixture changes fall back conservatively to `full`. Initial scoped allowlists cover docs, test-only changes (`.github/ci/test_pipeline.py` and approved leaf-module `src/test/**`) and a provably isolated single external module (with known reverse dependencies); production Java, resources, plugins, native code and cross-module changes remain full.

The standalone `ci-selection-shadow.yml` workflow runs on pull requests and feature-branch pushes, with an optional manual full-scope report, uploading the prediction report without skipping any real job or changing the actual Build/Render scope or required checks; default-branch pushes stay full. Selected result matrices are always explicit (skipped entries are empty arrays) so an empty matrix cannot be mistaken for success; selector and gate self-changes fall back to full. When scoped checks are enabled later, an always-running stable gate reports a definite conclusion even for docs-only changes; scoped gates never issue publication permission, and publication still requires the existing complete `reuse-verification-gate` evidence gate.

## Manual Execution and Local Checks

```bash
gh workflow run build-nightly-lattice.yml --repo LatticeTeam/Lattice --ref chore/publish-check
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-lattice.yml
```

The entry file no longer registers a push trigger on dev/pipeline. Manual dispatch runs the full nightly pipeline. Development branch validation does not alter the default branch or create a PR or merge.

## Repeated Publication and Selective Reruns

Fixed POMs exclude changing run/attempt values. Gradle JARs disable file timestamps and use reproducible order; Python normalizes ZIP metadata/timestamps and sorts base/native entries. Identical versions and inputs therefore reuse identical fixed Maven bytes. Schema 2 invalidates all three native caches once; existing different bytes at the same version remain conflicts.

Native/JNI patterns collect all attempts of the same run and keep separate directories. Assemble/gate validate every candidate, select the latest valid one per platform, and reject duplicate valid records within an attempt. `artifact_run_id` / `artifact_run_attempt` are separate from cached source provenance. Fresh JNI with an earlier manifest can carry forward only within the same run/source/version after matching the current library hash and binding/probe fingerprint. Old failures, wrong inputs or untrusted cross-run evidence cannot replace a failed job status. Preflight and PUT read-back GETs retry network errors, 429 and 5xx at most 4 times; 401/403 fail immediately, while 404 still means absent.
