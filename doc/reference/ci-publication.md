# CI 构建与 Maven 发布

`build-nightly-lattice` 从同一提交构建发布族，按 nightly channel 验证并上传至 `https://maven.kycraft.cn/maven/nightly/`。入口支持手动触发，并在每天 22:13 UTC（中国时间 06:13）定时运行；定时执行要求入口工作流位于 GitHub 默认分支。

## Nightly 更新提醒

公开发布的 nightly 在启动时异步读取一次 [Maven 元数据](https://maven.kycraft.cn/maven/nightly/cn/kycraft/lattice/lattice/maven-metadata.xml)。发布器按发布顺序追加版本。只有当前版本在列表中排在 `latest` 之前，才会收到更新提示，同日构建也按这个顺序判断。

客户端和专用服务端都会将结果写入日志。客户端每次进入世界时复用本次启动的检查结果，有新版就向本地玩家显示版本号和下载链接。玩家可以点击链接下载 JAR，退出游戏后手动替换旧文件。要关闭检查，请在 `config/fml.toml` 中设置 `versionCheck = false` 并重启。

## 工作流与制品接口

`build.yml` 在 PR 和默认分支 push 时运行。`build-nightly-lattice.yml` 共用发行工作流，并执行 Maven 发布和匿名回读。`client-compat-matrix.yml` 通过同一工作流取得聚合包，检查 `none`、`create`、`iris` 和 `create-iris`。`render-harness.yml` 使用同一 Maven 依赖执行独立的 Mesa 和逻辑检查。

| 阶段 | 职责 |
| --- | --- |
| Prepare | 用 Gradle 从 Maven 解析声明的 Box3D 版本，再用 LLVM 静态检查三平台库并验证发布方收据。固定源码、精确原生坐标、摘要和 Maven 发布计划。 |
| JVM 构建 | 并行执行主 JVM、插件和外部集成检查。需要原生资源的 Gradle 作业通过不可变 artifact ID 获取已验证的 JAR。 |
| 冻结 | 确认 Shadow JAR 含三份与上游字节一致且各出现一次的原生库，以及 Box3D 许可和第三方声明。Maven 和下载入口使用同一份 JAR。 |
| 门禁 | 确认必需作业成功，消费端和基础客户端收据对应同一聚合包。记录静态检查和三平台 `publisher-smoke` 收据。 |
| 夜间发布 | 先匿名核对原生 Maven 文件，再获取写凭据并上传已冻结的 Lattice 文件。随后校验公网的 Lattice 与 Box3D 字节，并重新构建消费端 fixture。 |

Gradle 缓存默认只读。只有默认分支上的定时 nightly 或启用 `cache-warmup` 的手动 nightly 授权 `jvm_export` 写入。撤销授权或设置 `gradle-cache-read-only` 可以切回只读。成功构建后执行缓存清理，排除本地任务输出。使用 GitHub cache API 按大小和最后访问时间审计缓存，起始预算为 7 GiB，收集一周的命中率和冷热耗时后再调整。历史原生缓存按现有保留期过期。

## Maven 镜像与瞬时下载重试

CI 的 `setup-lattice` 将 `.github/ci/maven-mirror.gradle` 复制到 Gradle 用户目录的 init.d，以 beforeSettings / beforeProject 注册仓库声明回调，在 settings 插件及 buildscript classpath 解析前把 Google Maven Central 镜像插入原 Central/Plugin Portal 的紧邻前方，保留原仓库回退与更早的自定义仓库优先级。镜像沿用原仓库的 content/configuration/attribute 过滤，并叠加自身的 exclusiveContent 排除，不扩大坐标范围；wrapper 的 repository descriptor copy API 保留后续声明的过滤。配置只存在于 CI Gradle 用户目录，`LATTICE_CI_GRADLE_INIT_SCRIPT` 让 TestKit 嵌套构建加载同一脚本。Python 入口只重试明确的依赖解析/下载异常段及其网络原因，最多 3 次并退避；测试或编译失败中的网络关键词不触发重试。

## 组织密钥

nightly 入口显式将 `KUAYUE_MAVEN_USERNAME` 与 `KUAYUE_MAVEN_PASSWORD` 映射为 Reposilite 的令牌名与令牌值作为 HTTP Basic。可复用调用链只向发布作业转发 `reposilite-name` / `reposilite-token`。构建与测试节点不接收 Maven 写凭据。

组织密钥的可访问范围必须包含 `LatticeTeam/Lattice` 仓库。Reposilite 路由必须覆盖所选仓库下的 `cn/kycraft/lattice/`、`lattice/build/` 与 `builder/lattice/`。发布器需要读写权限以校验上传，但不需要 MANAGER 权限。

## 发布保证与重试

发布器直接上传已验证的制品字节，不再运行 Gradle。主坐标保持 `cn.kycraft.lattice:lattice:<完整版本>`，Maven 与下载 JAR 字节一致。最终文件名不包含 GitHub Run ID 或 Attempt；POM build ID 稳定于源码 SHA，Run ID/Attempt 只保留在 CI 验证和发布回执中。服务器为上传内容生成 md5、sha1、sha256 与 sha512 sidecar，因此 CI 不把服务器生成的校验文件视作固定上传内容。Generator 保持内部；Gradle 插件实现与各插件 marker 一并发布。

内容相同的已有文件会复用，不同则失败。遇到 409、连接超时或网关错误（如 Cloudflare 524）需要重新下载比较。服务器可能在响应超时前已经保存请求体；内容一致即可继续发布。失败的回执记录部分发布状态；重试使用相同计划、发行包与证据上传缺失文件。失败不会自动删除已发布版本。发布前的固定文件冲突预检与公开复核的只读下载使用最多 4 路并发，全部通过后才按原顺序写入或执行公共 consumer；冲突与缺失仍按原路径顺序报错，写入顺序、元数据和回执语义保持不变。

标准 Reposilite PUT 不提供跨制品的事务，因此上传期间文件可能部分可见。固定文件完成后，发布器合并 `maven-metadata.xml` 并保留历史版本。仅包含本次构建的离线索引不得覆盖仓库历史。发布按仓库组串行化，本 CI 应是 Lattice 坐标的唯一写入方，以避免跨系统的元数据竞争。保持 `redeployment=false`。

## Box3D 发布与首次切换

Gradle 从 [Kuayue Maven releases](https://maven.kycraft.cn/maven/releases/) 解析普通依赖 `cn.kycraft.lattice:native-box3d`。在 `gradle.properties` 的 `latticeBox3dVersion` 填已发布的具体版本可复现构建。填 `latest.integration` 会按 Gradle 的版本排序选择最高可用版本，SHA 后缀不代表发布时间。使用 `--refresh-dependencies` 刷新解析，或使用 `--offline` 复用本地已缓存的依赖。

1. 当前依赖固定为 `1.0.0-b6f1af808a`，由源码提交 `b6f1af808a1a6d2e45beb34844dc671e51cd9814` 构建。三个平台均提供 `deferShapeMass`，可查阅[候选包验证](https://github.com/LatticeTeam/Lattice/actions/runs/52650276941)和[公开 Maven 回读](https://github.com/LatticeTeam/Lattice/actions/runs/52657109316)。留空 `source_sha` 可使用触发时默认分支的 HEAD。将 `latticeBox3dVersion` 设为发布记录中的完整版本号 `X.Y.Z-<10位SHA>`。
2. 运行全平台 `publish`。工作流在 Ubuntu 24.04 x64、Windows Server 2022 x64 和 macOS 15 arm64 上构建，各自从精确的候选聚合 JAR 再执行一次 JNI 探针。macOS 产物的部署目标为 12.0。清单记录 Linux glibc 要求、Windows PE 版本、部署目标、工具链及原生输入指纹。
3. 确认匿名公网回读通过并保存工作流的发布记录。记录包含 GAV、JAR 和逐平台库的 SHA-256、原生输入指纹及发布方收据。之后合入消费切换，运行 Build、客户端兼容和渲染工作流，再在默认分支跑一次 nightly 确认公网消费验证。
4. 部分文件上传成功时，使用冻结步骤摘要中的原始 run ID 和精确 artifact ID 执行 `resume`。工作流复用字节一致的已上传文件，补齐缺失文件后更新 metadata。若冻结归档已过期，恢复原字节或发布新版本。

便携性检查会用 Maven 依赖运行建模测试，同时在独立的 JVM 中执行 `testBox3DSource`，加载当前源码编译的 JNI 库，确认符合条件的动态刚体能开启批量质量计算。分发包仍使用 Maven 原生库。

运行源码检查需要 JDK 21、CMake 3.22 或更新版本和 C/C++ 工具链。运行 `./gradlew :modules:library:assemble -PlatticeBox3dFromSource=true` 可将本机库打入开发包。需要回退发布依赖时，将 `latticeBox3dVersion` 改回上一个已验证版本。

## 选择性验证影子模式

`pipeline.py select` 读取 GitHub 事件、Git 对象与仓内规则，产出 `full` / `scoped` / `docs` 三种模式、选择的任务/矩阵与触发规则。PR 使用事件 `base.sha`/`head.sha` 与 `merge-base` 到 head 的 diff；push 使用 `before`/`after` 并校验祖先关系。rename/copy 两端与删除均纳入路径集合；零 SHA、创建/删除 ref、tag、强推（非祖先）、merge queue、release、普通 dispatch、空 diff、diff 失败、未知路径、跨子系统/多模块合并、选择器或规则/工作流/fixture 自身改动一律保守回退 `full`。首批 scoped 白名单仅覆盖文档、仅测试白名单（`.github/ci/test_pipeline.py` 与已审核叶模块 `src/test/**`）和可证明隔离的单 external 模块（含已知反向依赖）；生产 Java、资源、插件、native、跨模块合并继续全量。

独立工作流 `ci-selection-shadow.yml` 在 PR 与功能分支 push 上运行并上传预测报告，也可手动生成全量范围报告，不跳过任何真实作业，不改变现有 Build/Render 的实际执行范围与 required check；默认分支 push 保持全量。全量/scoped 选择结果中的矩阵字段始终显式列出（跳过项为空数组），避免空矩阵被误当作成功；选择器与门禁自身改动回退全量。未来启用 scoped 门禁时使用始终运行的稳定 gate 回报（docs-only 也有明确结论），scoped gate 不产出发布许可，发布仍只能通过现有完整 `verification` 证据门禁。

## 本地验证

```bash
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint
./gradlew -PlatticeBox3dFromSource=true :modules:modelling:modelUnitTest
./gradlew :modules:modelling:testBox3DSource
```
