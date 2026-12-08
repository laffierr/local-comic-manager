---
name: tag-ui-chip-design
description: 标签 UI 使用 FilterChip 圆角小矩形 + FlowRow 布局，+ chip 创建新标签
metadata:
  type: project
---

# 标签 UI 设计

## 当前状态（已完成）
- 标签以 `FilterChip`（圆角小矩形）展示在 `FlowRow` 中，选中高亮、未选中描边
- 末尾 `+` chip → 点击展开行内输入框 + 确认/取消按钮
- 输入框和按钮用 `Row(verticalAlignment = CenterVertically)` 对齐
- 入口：合集详情页顶栏的 🏷️ 图标（Sell icon），点击进入"编辑标签"模式
- 编辑模式下点击漫画 → 弹出 `TagAssignDialog`

## 关键文件
- [LocalComicDetailScreen.kt](app/src/main/java/com/example/comiclibrary/ui/localcomics/LocalComicDetailScreen.kt) — TagAssignDialog 实现
- [LocalComicDetailViewModel.kt](app/src/main/java/com/example/comiclibrary/ui/localcomics/LocalComicDetailViewModel.kt) — 标签编辑逻辑

## 修复记录
- v0.8.3: 修复双+号（InputChip avatar+label 重复 → 改为 FilterChip 只保留 "+" 文字）和输入框对齐
