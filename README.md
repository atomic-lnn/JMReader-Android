# 禁漫阅读器 Android 版（JMReader-Android）

基于 **Kotlin + Jetpack Compose + Material 3（Android 8.0+）** 的 JMComic 原生安卓客户端，完整对标 [JMReader-iOS](https://github.com/atomic-lnn/JMReader-iOS) v1.1.3 协议与功能体验，无任何广告或追踪，支持通过 GitHub Actions 云端自动构建可直接安装的 `.apk`。

## 主要功能

- **完整 JM 移动端协议（v2.1.15）**：AES-256-ECB 响应解密、动态域名中心（`newsvr-2025.txt`）热更新、API / 图床并行延迟测速选线、图片垂直分块反混淆还原（原生 Bitmap + Canvas）
- **发现页三大栏目**：
  - **推荐**：官方专题横向浏览（含 `C108&推荐本本` 等专题与「查看更多」分页）
  - **最新**：最新作品瀑布流浏览与下拉刷新
  - **热门榜**：周榜 / 月榜 / 日榜（凌晨空榜自动回退本周）/ 最多爱心 / 总排行 / 最多图片 6 大榜单 + 9 个分类筛选
- **精准搜索与分类浏览**：综合 / 作者 / 标签范围搜索、全部 / 今日 / 本周 / 本月时间筛选、7 种排序（含本地收藏优先）、官方热门标签、繁简体双轨并发搜索、纯数字车号直达、作品详情页点击车号一键复制与点击标签 / 作者精准跳转搜索
- **原生阅读器**：
  - **连续滚动**：支持无缝拼接 / 紧凑 / 宽松页间距、缩放与画面宽度占比调节
  - **单页 / 双页（右→左）**：原生双指缩放（1x~4x）、双击定点放大、4 种画面适配、自动拼接服务器硬切产生的超扁切片碎片（`autoStitchSlices`）、顶部一键切换无缝滚动提示条、阅读器内实时切换图床分流、页级书签、屏幕常亮与深色模式压暗
- **书架与离线管理**：收藏、阅读历史、3 路并发分话 / 整本离线下载、坏页校验与一键修复补下、整话导出 PDF 分享、LRU 磁盘缓存上限控制
- **隐私与跨端互通**：指纹 / 面容 / 设备锁屏生物识别应用锁、剪切板车号静默识别、导入/导出 `jmreader-backup-v1` JSON 备份文件（与 `JMReader-iOS` 及 Windows 桌面版完全互通）

## 安装使用

1. 前往本仓库 [Releases](https://github.com/atomic-lnn/JMReader-Android/releases) 页面下载最新 `JMReader-Android-v*.apk`。
2. 在 Android 手机（Android 8.0 及以上）打开 `.apk` 并允许「安装未知应用」即可直接安装使用。

## 本地编译（Android Studio / Gradle）

```bash
gradle assembleRelease
# 生成的 APK 位于 app/build/outputs/apk/release/app-release.apk
```
