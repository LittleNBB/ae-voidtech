# 成本数据格式调研

- 日期：2026-11-28
- 源码基线：`neoforge-21.1.249-sources.jar`（MC 1.21.1）+ AE2 `1.21.1` @ `67d2a9b08`
- **本报告只做调研，不改代码**

---

## 0. 六个问题的答案速览

| # | 问题 | 答案 |
|---|---|---|
| Q1 | `ItemStack.CODEC` 能否直接用 | ⚠️ **能，但 count 上限只有 99** |
| Q2 | 标签用什么类型 | `TagKey<Item>` + `TagKey.codec(Registries.ITEM)` |
| Q3 | 「物品或标签」二选一 | `Codec.either(TagKey.codec, ItemStack.CODEC)` |
| Q4 | 数量用什么 | **`int`**（与 `ItemStack.getCount()` 一致），但要注意 99 限制 |
| Q5 | 项目内 Codec 范例 | `CoreLink` 用 `RecordCodecBuilder` + `StreamCodec` |
| Q6 | 整合包替换成本 | `ConditionalOps`（待确认，本项目未用过） |

---

## 1. Q1：`ItemStack.CODEC` 的真相

`net/minecraft/world/item/ItemStack.java`：

```java
public static final Codec<ItemStack> CODEC = Codec.lazyInitialized(
    () -> RecordCodecBuilder.create(p_347288_ -> p_347288_.group(
        ITEM_NON_AIR_CODEC.fieldOf("id").forGetter(ItemStack::getItemHolder),
        ExtraCodecs.intRange(1, 99).fieldOf("count").orElse(1).forGetter(ItemStack::getCount),
        DataComponentPatch.CODEC.optionalFieldOf("components", DataComponentPatch.EMPTY)
            .forGetter(p_330103_ -> p_330103_.components.asPatch())
    ).apply(p_347288_, ItemStack::new))
);
```

### 1.1 🔴 关键限制：count 被 `intRange(1, 99)` 卡死

**`ItemStack.CODEC` 无法表达 count > 99。** 这是本次调研最重要的发现。

后果：

| 场景 | 能否用 ItemStack.CODEC |
|---|---|
| 成本 8 个燧石 | ✅ |
| 成本 99 个铁锭 | ✅（边界） |
| **成本 100+ 个** | ❌ **解析失败** |
| 成本 1000+ 个（后期） | ❌ |

而且这个上限是**硬编码在 `ExtraCodecs.intRange(1, 99)`**，不是配置项。

**注意 `STREAM_CODEC` 不受此限**——它用 `buf.readInt()` 之类，网络传输没有 99 限制。
所以会出现「存档能存、JSON 不能写」的分裂。

### 1.2 三个字段的含义

| 字段 | 类型 | 本项目的态度 |
|---|---|---|
| `id` | `Holder<Item>` | ✅ 用 |
| `count` | 1–99 | ⚠️ **上限不够** |
| `components` | `DataComponentPatch` | ❌ **必须丢弃** |

`components` 要丢弃的理由（`UpgradeCost` 的既有约束）：
ME 通道按 `AEKey` 匹配（**不含组件**），背包通道按 `stack.is(item)` 匹配（**也不含组件**）。
若成本带了组件，两个通道的匹配语义都会与预期不符。

### 1.3 结论：不该直接用 `ItemStack.CODEC`

**理由**：
1. count 上限 99 不够用
2. 它带 `components`，而本项目明确禁止依赖组件
3. 它的 JSON 形状（`{id, count, components}`）比成本需要的复杂

**推荐**：自己定义一个 `CostEntry`，用 `TagKey` + `int` 显式表达。

---

## 2. Q2：标签用 `TagKey<Item>`

`net/minecraft/tags/TagKey.java`：

```java
public static <T> Codec<TagKey<T>> codec(ResourceKey<? extends Registry<T>> p_203878_) {
    return ResourceLocation.CODEC.xmap(
        p_203893_ -> create(p_203878_, p_203893_),
        TagKey::location);
}

public static <T> Codec<TagKey<T>> hashedCodec(ResourceKey<? extends Registry<T>> p_203887_) {
    // 接受 "#namespace:path" 形式
}
```

| 方法 | 接受的字符串 | 用途 |
|---|---|---|
| `codec(...)` | `namespace:path` | 不带 `#` |
| `hashedCodec(...)` | `#namespace:path` | **符合 Minecraft 惯例** |

**推荐用 `hashedCodec(Registries.ITEM)`**，因为数据包作者习惯写 `#forge:ingots/iron`。

**`HolderSet<Item>` 的情况**：在 `HolderSet.java` 里没有找到直接可用的 Codec 静态字段
（grep 无结果）。`HolderSet` 更多用于「一组物品」的场景，
而成本需要的是「一个来源（物品或标签）+ 一个数量」，`TagKey` 更贴合。

---

## 3. Q3：「物品或标签」用 `Codec.either`

```java
// 思路（非最终实现）
Codec<ItemOrTag> SOURCE_CODEC = Codec.either(
        TagKey.hashedCodec(Registries.ITEM),   // 左：标签 "#forge:ingots/iron"
        BuiltInRegistries.ITEM.holderByNameCodec()  // 右：具体物品 "minecraft:iron_ingot"
).xmap(
        either -> either.map(ItemOrTag.Tag::new, ItemOrTag.Item::new),
        src -> src instanceof ItemOrTag.Tag t
                ? Either.left(t.tag())
                : Either.right(((ItemOrTag.Item) src).holder()));
```

**为什么不用 `Ingredient`**：

| 类型 | 适合成本吗 | 原因 |
|---|---|---|
| `Ingredient` | ❌ | 它表达「一组可接受的物品」，用于配方匹配。**没有数量语义**，且 1.21 里它的序列化偏重 |
| `SizedIngredient` | ⚠️ | 有数量，但语义仍是「配方原料」，且同样继承 `Ingredient` 的复杂性 |
| **自定义 `CostEntry`** | ✅ | 只含「来源 + 数量」，语义最窄最清楚 |

**倾向自定义**：成本不是配方，两者的边界应该分开。用 `Ingredient` 会把
配方的语义（替换、匹配规则）带进来，而成本只需要「这个物品 / 这个标签，要几个」。

---

## 4. Q4：数量用 `int`

| 候选 | 评价 |
|---|---|
| `int` | ✅ 与 `ItemStack.getCount()` 一致；99 的问题是 Codec 的，不是 `int` 的 |
| `long` | 理论上更安全，但与 `ItemStack` 交互时要窄化，增加复杂度 |

**推荐 `int`**，但在**校验期**限制上限（例如 ≤ 64×36，一个背包的量级）。
理由：成本大到超过整背包意义不大，不如改成需要更高级的材料。

> ⚠️ 注意这与 Q1 的 99 限制是**两个不同的上限**：
> - `ItemStack.CODEC` 的 99 是**序列化格式**的限制（与我们无关，因为不用它）
> - 我们自己的上限是**设计选择**（可以定 99、999 或别的）

---

## 5. Q5：项目内的 Codec 范例

`src/main/java/dev/voidcore/logic/CoreLink.java` 是项目**唯一**已有的自定义 Codec：

```java
// 用法示意（真实代码在其文件中）
public static final Codec<CoreLink> CODEC = RecordCodecBuilder.create(inst -> inst.group(
        ResourceLocation.CODEC.fieldOf("dimension").forGetter(CoreLink::dimension),
        BlockPos.CODEC.fieldOf("pos").forGetter(CoreLink::pos)
).apply(inst, CoreLink::new));

public static final StreamCodec<RegistryFriendlyByteBuf, CoreLink> STREAM_CODEC = ...;
```

**成本 Codec 应照这个风格**：`RecordCodecBuilder` + 配套 `StreamCodec`。

---

## 6. Q6：整合包替换——`ConditionalOps`

NeoForge 提供 `net.neoforged.neoforge.common.conditions.ConditionalOps`
（在 `RegistryDataLoader` 里被用到，见 `RegistryDataLoader.java:207`：

```java
Decoder<Optional<E>> decoder = net.neoforged.neoforge.common.conditions.ConditionalOps
    .createConditionalCodec(net.neoforged.neoforge.common.util.NeoForgeExtraCodecs.decodeOnly(p_326476_));
```

**能力**：让数据包 JSON 里带 `neoforge:conditions`，不满足时该元素**不被加载**。
这支持「某整合包里禁用某节点」，但**不支持「替换成本内容」**。

替换需要另一套机制（数据包优先级覆盖：高优先级包的同 id 节点整体覆盖低优先级）。
**本项目现在的 Loader 已经按 MC 的 `ResourceManager` 优先级工作**（`UpgradeNodeLoader` 用
`listResources`），所以「整合包覆盖成本」是靠**整节点覆盖**实现的，不是靠条件。

> ⚠️ **未核实**：`ConditionalOps` 的确切 API 与最佳用法。本报告只确认它存在且被
> `RegistryDataLoader` 使用，没有深入研究它的 `ICondition` 体系。

---

## 7. 推荐的数据结构

基于以上调研：

```json
{
  "levels": [
    {
      "costs": [
        { "item": "minecraft:flint", "count": 8 },
        { "tag":  "forge:ingots/copper", "count": 16 }
      ]
    }
  ]
}
```

用**两个字段名区分**（`item` / `tag`）而不是靠 `#` 前缀：

| 方案 | 优点 | 缺点 |
|---|---|---|
| `item` / `tag` 两个字段 | 语义显式，校验容易 | 与 MC 的 `#` 惯例不一致 |
| 一个 `id` 字段 + `#` 前缀 | 符合 MC 惯例 | 需要 `hashedCodec`，且作者容易漏 `#` |
| `Codec.either` 自动判别 | 两者都能写 | 错误信息可能不直观 |

**推荐「两个字段」**：成本是给**整合包作者**看的，显式比简洁重要。
在加载期可以同时接受 `#` 前缀写法作为兼容。

---

## 8. 必须写入设计文档的约束

| # | 约束 | 依据 |
|---|---|---|
| 1 | **不要用 `ItemStack.CODEC`** | count 上限 99 + 带 components |
| 2 | 标签用 `TagKey.hashedCodec(Registries.ITEM)` 或等价 | MC 惯例 |
| 3 | 自定义 `CostEntry`，不用 `Ingredient` | 成本≠配方 |
| 4 | 数量用 `int`，上限是**设计选择**（建议 ≤ 2304） | 一个背包量级 |
| 5 | 成本 JSON 用 `item` / `tag` 双字段 | 显式优于紧凑 |
| 6 | 必须配套 `StreamCodec` | GUI/网络需要 |

---

## 9. 未核实项

| # | 项 | 状态 |
|---|---|---|
| 1 | `ConditionalOps` 的完整 API | 只确认存在与被使用，未深入研究 |
| 2 | `HolderSet` 的 Codec | grep 未找到直接可用的静态 Codec |
| 3 | `Ingredient` 在 1.21.1 的确切序列化格式 | 未读源码，只根据设计语义排除 |
| 4 | 是否有更合适的现成类型（如 `SizedIngredient`） | 未深入，倾向自定义 |
