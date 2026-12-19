# 本地依赖

本仓库不包含第三方二进制 JAR。构建前请将以下文件放到本目录（文件名需保持一致）：

- `astraisland-sdk.jar`：星流「星河岛」SDK。来源：<https://astraflow.cc/island/download.html>，按 PolyForm Noncommercial License 1.0.0 授权，仅限非商业用途；商业使用需另行取得星流授权。
- `libxposed-api-102.jar`
- `libxposed-service-102.jar`
- `libxposed-service-interface-102.jar`：LSPosed / LibXposed API 102 相关组件，具体获取方式与许可证以 LSPosed / LibXposed 项目发布页为准。

这些文件被 `.gitignore` 排除，避免在公开仓库中分发第三方二进制。
