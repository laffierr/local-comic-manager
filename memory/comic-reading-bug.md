---
name: comic-reading-bug
description: 漫画阅读器无法加载子漫画图片——已修复验证通过 (v0.8.5)
metadata:
  type: project
---

# 漫画阅读 Bug：点击子漫画后不显示图片

**状态：✅ 已修复并验证 (v0.8.5, versionCode 34)**

## 根因

子漫画 URI 是 document URI（`/tree/.../document/...` 格式），但 `DocumentFile.isTreeUri()` 只看 path 第一个 segment 是不是 `"tree"`，不区分纯 tree URI 和 document URI。这导致 `fromTreeUri()` 将 document URI 错当成 tree URI，创建内部 docId 错误的 TreeDocumentFile → `listFiles()` 返回空。

## 最终修复 (v0.8.5)

[ImageEnumerator.kt](app/src/main/java/com/example/comiclibrary/util/ImageEnumerator.kt)：

1. **`resolveSubfolderViaRoot(rootTreeUri, subfolderUri)`**（新增）：从根 tree URI（有 SAF 权限）遍历目录树定位子文件夹
   - 解析 document URI 中的 documentId，计算相对于根目录的路径
   - 用 `DocumentFile.findFile()` 逐级导航到目标子文件夹
   - 对找到的 TreeDocumentFile 调用 `listFiles()` 获取图片列表

2. **`listImageUrisBatched`** 方案 A（首选）使用上述方法

3. **`resolveDocumentFile`**：document URI 只用 `fromSingleUri`，不做 `fromTreeUri` 尝试

4. **`buildChildrenQueryUri`**：document URI 跳过 step 1（自身 tree URI 误判），优先使用根 tree URI

## 测试验证

2026-06-22 在模拟器（Pixel 7, API 36）上自动测试通过：
- 从合集详情页点击子漫画 → 阅读器正确显示 5 页
- "上一本/下一本"导航正常（漫画A ↔ 漫画B）

## 版本历史
- v0.8.2 ~ v0.8.4: 多次尝试但未解决
- v0.8.5: resolveSubfolderViaRoot 目录树遍历方案，**最终修复**
