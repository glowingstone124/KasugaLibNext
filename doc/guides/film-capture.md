# 影片录制

影片控制器和录制工具属于可选 demo 内容，已经移到 [Lattice-Demos](https://github.com/KasugaLibGroup/Lattice-Demos) 的 `sources/` 与 `tools/`，客户端资源包和舞台数据包也由该仓库维护。核心仓库不再定义 影片专用 Gradle 属性，也不会把影片资源注入 `contentTesting` source set。

把 `lattice-cinematics-client.zip` 安装到客户端资源包，把 `lattice-cinematics-data.zip` 安装到测试世界的 `datapacks/`。需要验证公开脚本 API 的相机、场景、灯光和后处理时，可安装 `lattice-lattice-showcase.zip`。

使用外置仓库的录制工具，并把生成的视频、临时世界和光影包放在两个仓库之外。
