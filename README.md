# OFD 转 PDF

一个基于 JavaFX 和 [ofdrw](https://github.com/ofdrw/ofdrw) 的 OFD 批量转 PDF 桌面工具。安装包内置 Java 运行时，无需单独安装 Java。

![应用截图](screenshot.png)

## 功能

- 选择或拖入 OFD 文件、文件夹，支持批量转换和扫描子文件夹
- 默认在源文件旁生成同名 PDF，也可指定统一的输出目录
- 转换可能无法完整保留复杂图形、字体和电子签章；仅需预览 OFD 时可使用 [ofdrw-viewer](https://github.com/ofdrw/ofdrw-viewer)

## 下载与使用

从 [GitHub Releases](https://github.com/akb21/OFD2PDF/releases) 下载适用于 Windows x64、Linux x64 或 Linux arm64 的安装包。启动后选择文件或文件夹，也可直接拖入窗口，然后开始转换。

## 开发

需要 OpenJDK 25 或更高版本。

```bash
./gradlew run
./gradlew test
```

打包命令：`./gradlew packageWindows` 或 `./gradlew packageDeb`，生成文件位于 `build/jpackage/package/`。

## 许可证

- [Apache License 2.0](LICENSE)
- [免责声明](DISCLAIMER.md)
- [ofdrw 第三方许可证](packaging/assets/ofdrw_LICENSE)
