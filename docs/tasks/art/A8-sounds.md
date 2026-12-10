# A8 — 音效接入

> **状态**：⬜ 未开始 ｜ **工作量**：小 ｜ **依赖**：无
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

建 `sounds.json`，给 5 类关键行为加自定义音效。

---

## 现状（实测）

- **`assets/voidcore/sounds.json` 不存在** —— 没有注册任何自定义音效
- `playSound` 调用 8 处，**全部用原版音效**（如 `SoundEvents.ARMOR_EQUIP_GENERIC`）

---

## 必读文件

```
src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java   发电/吞噬，搜 playSound
src/main/java/dev/voidcore/event/GenesisHandler.java                    核心合成音效
src/main/java/dev/voidcore/armor/VoidArmorEvents.java
src/main/resources/assets/voidcore/                               确认无 sounds.json
```

---

## 改造要求

### 1. 建 `sounds.json`

位置：`src/main/resources/assets/voidcore/sounds.json`

格式参考（MC 标准）：

```json
{
  "block.voidcore.power_core.ambient": {
    "category": "block",
    "sounds": [
      { "name": "voidcore:block/power_core_ambient", "stream": false }
    ]
  }
}
```

音效文件放 `src/main/resources/assets/voidcore/sounds/block/`。

### 2. 覆盖 5 类行为

| 行为 | 音效类型 | 建议文件名 |
|---|---|---|
| 吞噬物品 | 短促吸收声 | `block/core_consume` |
| 发电启动 | 机械启动声 | `block/core_start` |
| 升级完成 | 上扬提示音 | `ui/upgrade_complete` |
| 传送门开启 | 空间撕裂声 | `block/portal_open` |
| 侵蚀展开 | 扩散声 | `block/erosion_expand` |

### 3. 音效文件从哪来

**这是本任务最大的不确定项**。三个选项：

1. **程序化生成**（用 Python 合成简单的正弦/噪声波形）—— 可行，质量一般
2. **用免费音效库**（如 freesound.org 的 CC0 素材）—— 质量好，但需要下载
3. **先留占位**，等有素材再换 —— 建好 `sounds.json` 结构，先指向原版音效

**建议选 3**：先把结构建好，指向原版音效占位，之后换素材只需改 json。这样不阻塞，也不会做出难听的音效。

---

## 技术要求

1. `sounds.json` 格式必须正确（格式错会导致整个资源包音效失效）
2. 音效文件用 `.ogg` 格式（MC 标准）
3. `category` 要合理（`block` / `ui` / `player` / `ambient`）
4. 音量平衡：不刺耳、不盖过原版

---

## 验收标准

- [ ] `sounds.json` 存在且格式正确（启动日志无音效加载错误）
- [ ] 5 类行为有音效
- [ ] 音量平衡
- [ ] `mc_gradle build` 通过

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| `sounds.json` 格式错 | 一个逗号错会导致整个资源包的音效全部失效，且日志提示不明显 |
| 音效文件格式 | 必须是 `.ogg`（Vorbis），`.wav` 和 `.mp3` 都不行 |
| 音效太响 | MC 里音效音量是相对的，太响会盖过原版音效 |
| 服务端也要能加载 | `sounds.json` 在 resources 里，服务端也会读，不要放客户端专属内容 |
