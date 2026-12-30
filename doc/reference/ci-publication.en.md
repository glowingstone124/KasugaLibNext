# CI Builds and Maven Publication

`build-nightly-lattice` builds the publication family from one commit using the nightly channel, verifies it, and uploads it to `https://maven.kycraft.cn/maven/nightly/`. It supports manual dispatch and a daily schedule at 22:13 UTC (06:13 China time); scheduled execution requires the entry workflow to be on the GitHub default branch.

## Nightly update notices

Published nightly builds fetch [Maven metadata](https://maven.kycraft.cn/maven/nightly/cn/kycraft/lattice/lattice/maven-metadata.xml) once in the background at startup. The publisher appends versions in publication order. An update is available when the installed version appears before `latest` in that list, including for builds published on the same day.

Clients and dedicated servers log the result. Each time the player joins a world, the client reuses the startup result and shows the versions and a download link in local chat if an update is available. Follow the link to download the JAR and close the game before replacing the old file. To disable checks, set `versionCheck = false` in `config/fml.toml` and restart.

## Workflows and artifact interfaces

`build.yml` runs on pull requests and default-branch pushes. `build-nightly-lattice.yml` uses the same distribution workflow and adds publication and anonymous verification. `client-compat-matrix.yml` uses the bundle-only path and checks `none`, `create`, `iris`, and `create-iris`. `render-harness.yml` uses the same Maven dependency for its standalone Mesa and logic checks.

| Stage | Responsibility |
| --- | --- |
| Prepare | Resolve the declared Box3D version from Maven using Gradle. Check the three platform binaries with LLVM and validate their publisher receipts. Freeze the source, exact native coordinate, hashes and Maven publication plan. |
| JVM build | Run the main JVM, plugin and external integration branches in parallel. Pass the prepared native JAR by immutable artifact ID to the Gradle builds that need it. |
| Freeze | Verify the Shadow JAR has all three original native libraries, each exactly once, plus the Box3D license and third-party notices. Copy the same JAR to the Maven and download paths. |
| Verification | Require successful jobs and matching consumer and baseline client receipts for the frozen bundle. Record native static checks and the three `publisher-smoke` receipts. |
| Nightly publication | Check the public native Maven files before taking write credentials. Upload the frozen Lattice files, then check the public Lattice and Box3D bytes and build the consumer fixture again. |

Gradle caches default to read-only. A scheduled nightly or a manual default-branch nightly with `cache-warmup` authorizes only `jvm_export` to save. To roll back cache writes, withdraw its grant or set the setup action's `gradle-cache-read-only` input. Cache cleanup runs after successful builds and excludes local task outputs. Review cache size and last access with the GitHub cache API, target at most 7 GiB, and collect a week of hit rates and cold and warm timings before adjusting the budget. Let old native caches age out under the existing retention policy.

## Maven Mirror and Transient Download Retries

CI `setup-lattice` copies `.github/ci/maven-mirror.gradle` into the Gradle user home init.d directory. beforeSettings / beforeProject register repository declaration callbacks before settings plugins and buildscript classpaths resolve. The Google Maven Central mirror is inserted immediately before the original Central/Plugin Portal repository, preserving its fallback and the priority of earlier custom repositories. It retains original content/configuration/attribute filters plus its own exclusiveContent exclusions; the wrapper repository descriptor copy API preserves filters declared later without broadening available coordinates. This only affects the CI Gradle user home. `LATTICE_CI_GRADLE_INIT_SCRIPT` also applies it to nested TestKit builds. Python retries at most 3 times with backoff only for explicit dependency resolution/download failure sections with network causes; network words in test or compilation failures never trigger retries.

## Organization Secrets

The nightly entry explicitly maps `KUAYUE_MAVEN_USERNAME` and `KUAYUE_MAVEN_PASSWORD` to the Reposilite token name and secret for HTTP Basic. The reusable call chain forwards these as reposilite-name/token only to publication. Build and test nodes receive no Maven write credentials.

Organization secret access must include the LatticeTeam/Lattice repository. Reposilite routes must cover `cn/kycraft/lattice/`, `lattice/build/` and `builder/lattice/` under the selected repository. The publisher requires rw to verify uploads, without MANAGER privileges.

## Publication Guarantees and Retries

The publisher uploads verified artifact bytes without running Gradle again. The primary coordinate remains `cn.kycraft.lattice:lattice:<full-version>`, with identical Maven and download JAR bytes. No final filename includes the GitHub Run ID or Attempt; POM build IDs are stable for the source SHA, while Run ID/Attempt remain only in CI verification and publication receipts. The server generates the md5, sha1, sha256 and sha512 sidecars for uploaded content, so CI does not treat those generated files as fixed uploads. Generator stays internal; the Gradle implementation and plugin markers are published together.

Identical existing files are reused; different files fail. A 409, connection timeout or gateway error such as Cloudflare 524 requires a download comparison. The server may have stored the body before the response timed out; matching content allows publication to continue. A failed receipt records partial publication; retries use the same plan, bundle and evidence to upload missing files. Failures do not automatically delete published versions. Read-only preflight conflict checks and public verification downloads use up to four concurrent readers; all reads must pass before the original write order or public consumer runs, and conflict or missing-file errors still report in the original path order with unchanged write order, metadata and receipt semantics.

Standard Reposilite PUT has no transaction across publications, so files may be partially visible during upload. After fixed files are complete, the publisher merges maven-metadata.xml and preserves prior versions. An offline index containing only this build must not replace repository history. Publication is serialized per repository group, and this CI should be the sole writer for Lattice coordinates to avoid metadata races across systems. Keep redeployment=false.

## Box3D release and first rollout

`cn.kycraft.lattice:native-box3d` is a regular Gradle dependency from [Kuayue Maven releases](https://maven.kycraft.cn/maven/releases/). Set `latticeBox3dVersion` in `gradle.properties` to an exact published version for repeatable builds. Set it to `latest.integration` to let Gradle select the highest available version by Gradle's ordering. SHA suffixes do not encode publication order. Use `--refresh-dependencies` to refresh resolution or `--offline` to build against cached dependencies.

1. The consumer pins `1.0.0-b6f1af808a`, built from `b6f1af808a1a6d2e45beb34844dc671e51cd9814`. This version includes `deferShapeMass` on all three platforms. See the [candidate checks](https://github.com/LatticeTeam/Lattice/actions/runs/52650276941) and the [public Maven readback](https://github.com/LatticeTeam/Lattice/actions/runs/52657109316). Leave `source_sha` blank to build the default branch HEAD at dispatch. Set `latticeBox3dVersion` to the exact `X.Y.Z-<10-character SHA>` from the publication record.
2. Run `publish` with all platforms. The workflow builds on Ubuntu 24.04 x64, Windows Server 2022 x64 and macOS 15 arm64, then reruns each host's JNI probe against the exact aggregate candidate JAR. The macOS build targets macOS 12.0. The manifest records Linux glibc requirements, Windows PE versions, the deployment target, toolchains and native source fingerprints.
3. Confirm the anonymous public readback and save the publication record from the workflow. It contains the GAV, JAR and library SHA-256 values, native input fingerprints and publisher receipts. Enable the Maven consumer change after that record is available. Run the Build, client compatibility and rendering workflows, then run a default-branch nightly and confirm the public consumer check.
4. For a partial upload, dispatch `resume` with the exact candidate run and artifact IDs from the freeze summary. A matching upload is reused and the workflow fills missing files before updating metadata. If the frozen artifact has expired, recover its original bytes or publish a new version.

The portable CI job runs the modelling tests against the Maven dependency. It also runs `testBox3DSource` in a separate JVM with the JNI library compiled from this checkout. This checks that eligible dynamic bodies start a deferred mass batch while keeping the Maven libraries in distribution packages.

Use JDK 21, CMake 3.22 or newer and a C/C++ toolchain to run the source check. To package the local platform for development, run `./gradlew :modules:library:assemble -PlatticeBox3dFromSource=true`. To roll back the release dependency, restore the previous verified `latticeBox3dVersion`.

## Selective Verification Shadow Mode

`pipeline.py select` reads the GitHub event, Git objects and in-repository rules and produces a `full` / `scoped` / `docs` mode with selected tasks/matrices and trigger rules. Pull requests use event `base.sha`/`head.sha` and the diff from `merge-base` to head; pushes use `before`/`after` with an ancestor check. Rename/copy both sides and deletions enter the path set. Zero SHAs, ref creation/deletion, tags, force pushes (non-ancestor history), merge queue, release, ordinary dispatch, empty diffs, diff failures, unknown paths, cross-subsystem/multi-module changes, and selector/rule/workflow/fixture changes fall back conservatively to `full`. Initial scoped allowlists cover docs, test-only changes (`.github/ci/test_pipeline.py` and approved leaf-module `src/test/**`) and a provably isolated single external module (with known reverse dependencies); production Java, resources, plugins, native code and cross-module changes remain full.

The standalone `ci-selection-shadow.yml` workflow runs on pull requests and feature-branch pushes, with an optional manual full-scope report, uploading the prediction report without skipping any real job or changing the actual Build/Render scope or required checks; default-branch pushes stay full. Selected result matrices are always explicit (skipped entries are empty arrays) so an empty matrix cannot be mistaken for success; selector and gate self-changes fall back to full. When scoped checks are enabled later, an always-running stable gate reports a definite conclusion even for docs-only changes; scoped gates never issue publication permission, and publication still requires the existing complete `verification` evidence gate.

## Local verification

```bash
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint
./gradlew -PlatticeBox3dFromSource=true :modules:modelling:modelUnitTest
./gradlew :modules:modelling:testBox3DSource
```
