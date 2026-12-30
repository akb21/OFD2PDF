# OFD 转 PDF

> 桌面端批量转换工具，开箱即用，无需配置 Java 环境。

## 下载安装

前往 [Releases](../../releases) 下载对应平台安装包：
- Windows x64：`.exe`（内置 Java）；或 `*-windows-x64-no-runtime-*.zip`
- Linux x64 / arm64：`.deb`（内置 Java）；或对应平台的 `*-linux-*-no-runtime-*.zip`

`.exe` 和 `.deb` 内置 Java，安装后即可启动。`no-runtime` ZIP 不含 Java 运行时，需自行安装 Java 25+；解压后在 Windows 运行 `bin\ofd2pdf.bat`，在 Linux 运行 `bin/ofd2pdf`。

## 使用说明

![应用主界面](docs/screenshot-main.png)

1. 拖入 `.ofd` 文件或文件夹（支持**包含子文件夹**）
2. 选择输出位置（默认在原文件旁生成同名 `.pdf`）
3. 点击开始转换

> 💡 截图仅为示意，实际界面以最新版本为准。

## 注意事项

⚠️ OFD→PDF 转换为有损操作，电子签章、复杂图形可能失真，仅用于交换存档。  
预览 OFD 请使用 [ofdrw-viewer](https://ofdrw.github.io/ofdrw-viewer/)。

## 开发者指南

- 环境：OpenJDK 25+
- 运行：`./gradlew run`（Windows: `gradlew.bat run`）
- 测试：`./gradlew test`
- 打包：`./gradlew packageWindows` / `./gradlew packageDeb`
- 可用 `-PpackageDate=yyyyMMdd` 固定打包日期以复现产物文件名。
- launcher 默认最大堆内存为 1 GiB，可用 `-PlauncherMaxHeap=768m` 调整；同样作用于 `run` 与 no-runtime 启动脚本。
- 许可：本项目 Apache-2.0｜上游 ofdrw MIT

## 许可证

[Apache License 2.0](LICENSE) | [ofdrw MIT License](packaging/assets/ofdrw_LICENSE) | [免责声明](DISCLAIMER.md)
