# 「物品成本」数据化实现调研（1.21.1 / NeoForge 21.1.249）
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


> 目标：为 `voidcore` 的 `UpgradeCost` 数据结构提供源码级依据。
> **本文只是调研产物，不含任何代码改动。**

调研环境：
- 项目根：`X:\AI\AI对话\我的世界模组开发\void-core`
- 参考模组源码：`X:\AI\AI对话\我的世界模组开发\参考模组\`（其中 6 个模组为 **MC 1.21.1 + NeoForge 21.1.x**，与目标版本同一代：FTB-Quests `21.1.265`、TrashCans `21.1.248`、Mekanism `21.1.200`、AE2-Lightning-Tech-Reborn `21.1.220`、Applied-Energistics-2 `21.1.169`、OmniSequence-Transfinite `21.1.220`、Flux-Networks `21.1.64`）

## 0. 调研方法与本轮的限制（**必须先读**）

约定本文的两种标记：

- **【源码确认】**：我在本机**真实存在的 Java 源文件**里读到了该行。所有此类结论都给出 `文件:行号`。
- **【推测】**：基于 API 形状/同代模组用法推断，未读到权威实现。

### ⚠ 限制一：读不到 `neoforge-21.1.249-sources.jar` 的内容

任务要求从 `void-core\build\moddev\artifacts\neoforge-21.1.249-sources.jar` 里给出 `ItemStack.CODEC` 的**确切 文件:行号**。

**这一点本轮做不到。** 该 jar 存在（已确认），但：

1. 本会话**没有 shell / 解压 / 执行工具**（`read` 对它返回 `Error: binary file`）；
2. 项目内与 Gradle 缓存内都不存在已解压的 `net/minecraft/**` 源码树（已用 glob 搜索 `**/net/minecraft/world/item/ItemStack.java`，无结果）；
3. 任务禁止联网。

因此 **Q1 中「Minecraft 自身源码的文件:行号」我无法提供**，按项目规范标记为 **UNVERIFIED**，交由 D 环用 `javap` 或解压 sources jar 核验。

**替代方案（本文实际采用）**：用**同代（1.21.1 / NeoForge 21.1.x）真实模组源码中的调用点**作为"该 API 在 1.21.1 确实长这样"的证据。调用点无法证明内部实现，但足以证明**签名、泛型参数、是否需要 RegistryOps、Codec 是否可用**——而这些恰好是设计 `UpgradeCost` 真正需要的。

### ⚠ 限制二：`c:` 命名空间在 1.21.1 已不适用

任务描述里的 `"#c:ingots/iron"` 是 **1.16~1.20 的旧写法**。1.21.1 的 NeoForge 通用标签统一在 **`c:`** 命名空间下，**【源码确认】**：

- `参考模组\AppliedFlux\src\main\java\com\glodblock\github\appflux\util\AFTags.java:11`
  `TagKey.create(Registries.ITEM, ResourceLocation.parse("c:ingots/insulating_resin"))`
- 同文件 `:12-16` 全为 `c:gems/redstone`、`c:dusts/diamond` 等
- 全语料搜索 `"tag": "forge:` 在 1.21.1 的 `data/` 下 **0 命中**。

结论：成本 JSON 里要写 **`"#c:ingots/iron"`**（或 `{"tag": "c:ingots/iron"}`，见 Q2）。

---

## Q1. `ItemStack` 在 1.21.1 怎么做 Codec？

### 1.1 `CODEC` 与 `STREAM_CODEC` 的区别【源码确认】

两者是**两套不同用途**的编解码器，不能互换：

| | `ItemStack.CODEC` | `ItemStack.STREAM_CODEC` |
|---|---|---|
| 用途 | 持久化（JSON / NBT 存档、数据包） | 网络同步 |
| 载体 | `DynamicOps<T>`（`JsonOps` / `NbtOps`） | `RegistryFriendlyByteBuf` |
| 是否需要注册表 | **视内容而定**（见 1.2） | **强制需要**（类型即带注册表上下文） |
| 语义 | 空栈会失败（需 `OPTIONAL_CODEC`） | 可编码空栈 |

**`STREAM_CODEC` 的泛型参数是 `RegistryFriendlyByteBuf`（不是 `FriendlyByteBuf`）——这是 1.21 的关键变化，源码确认：**

- `参考模组\FTB-Quests\common\src\main\java\dev\ftb\mods\ftbquests\net\GiveItemToPlayerMessage.java:18`
  `ItemStack.STREAM_CODEC, GiveItemToPlayerMessage::stack,`
- `参考模组\Applied-Energistics-2\src\main\java\appeng\api\stacks\AEItemKey.java:251`
  `ItemStack.STREAM_CODEC.encode(data, stack);`（`data` 为 `RegistryFriendlyByteBuf`）
- `参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\firmament\recipe\FirmamentConversionRecipe.java:59`
  `ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list());`

> **对本项目的直接影响**：`UpgradeNodeCodec.STREAM_CODEC`（`void-core\src\main\java\dev\voidcore\upgrade\UpgradeNodeCodec.java:113`）已经用的是 `StreamCodec<RegistryFriendlyByteBuf, UpgradeNode>`，所以一旦 `UpgradeCost` 走 `ItemStack.STREAM_CODEC`，**网络侧不需要改类型**。这点已满足。

### 1.2 `ItemStack.CODEC` 要不要 `RegistryOps`？

**要，只要栈里带有"引用注册表对象的组件"。**

**【源码确认】反面证据（不带组件时，裸 `Ops` 也能跑）**
- `参考模组\Applied-Energistics-2\src\test\java\appeng\util\AECodecsTest.java:38`
  `return ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, stack).getOrThrow().toString();`
  —— 这里对 `Items.STICK.getDefaultInstance()`（`AECodecsTest.java:45`）直接用了裸 `NbtOps`，因为木棍没有任何 registry-bound 组件。

**【源码确认】正面证据（带组件/引用注册表时必须用 RegistryOps）**
整个语料共 **71 处** `createSerializationContext(...)`，即"从 `RegistryAccess` 造一个带注册表的 Ops"：

- `参考模组\TrashCans\src\main\java\com\supermartijn642\trashcans\TrashCanBlockEntity.java:67`
  `NOT_LIMITED_ITEM_STACK_CODEC.parse(registryAccess.createSerializationContext(NbtOps.INSTANCE), tag)`
- `参考模组\FTB-Quests\common\src\main\java\dev\ftb\mods\ftbquests\quest\QuestObjectBase.java:114`
  `ItemStack.SINGLE_ITEM_CODEC.parse(provider.createSerializationContext(NbtOps.INSTANCE), compoundTag)`
- `参考模组\OmniSequence-Transfinite\src\main\java\com\atir\molecularmanipulator\crafting\MatterRecipeBridge.java:780`
  `var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);`

**为什么必须**：`ItemStack.CODEC` = `ITEM_CODEC` + `count` + `DataComponentPatch.CODEC`。`DataComponentPatch` 的值可以是附魔（`Holder<Enchantment>`）、药水、自定义 `DamageType`、以及 **本模组自己的 `CoreLink`（内含 `ResourceKey<Level>`）**。解析这些值时，Codec 需要**从注册表按 id 反查**，而纯 `JsonOps` 没有注册表，只能报错。`RegistryOps` 就是把 `RegistryAccess` 挂到 `DynamicOps` 上的那一层。

### 1.3 **【推测】** MC 源码内的定义位置

未读到源码，以下仅为形状估计，**不可当作事实**：
- `ItemStack.CODEC` 大概在 `net.minecraft.world.item.ItemStack` 内、由 `ITEM_NON_AIR_CODEC` + `EXTENDED_COUNT_CODEC`(?)+ `DataComponentPatch.CODEC` 组成；
- `ItemStack.STREAM_CODEC` 是 `StreamCodec.composite(...)` 组合，泛型 `<RegistryFriendlyByteBuf, ItemStack>`。

→ **交给 D 环验证**：解开 sources jar，在 `net/minecraft/world/item/ItemStack.java` 内搜索 `CODEC` / `STREAM_CODEC` 两个字段的声明行。

### 1.4 1.21.1 可用的 `ItemStack` Codec 全家【源码确认存在】

| 名称 | 证据 | 语义 |
|---|---|---|
| `ItemStack.CODEC` | `AECodecs.java:77` | 严格，空栈失败 |
| `ItemStack.OPTIONAL_CODEC` | `AECodecs.java:80` | 允许空栈 |
| `ItemStack.SINGLE_ITEM_CODEC` | `AECodecs.java:57`、`Mekanism\src\api\java\mekanism\api\SerializerHelper.java:131` | 数量恒为 1 |
| `ItemStack.STRICT_CODEC` | `引用: CrystalCatalyzerOutput.java:37`、`QuartzCuttingRecipe.java:33` | 带组件严格比对 |
| `ItemStack.OPTIONAL_STREAM_CODEC` | `CrystalCatalyzerOutput.java:76` | 网络，允许空 |
| `ItemStack.STREAM_CODEC` | `AEItemKey.java:251` | 网络 |

> ⚠ **`ItemStack.CODEC` 的 `count` 有上限**。Mekanism 专门写了一个绕开上限的 Codec，并在注释里明说，**【源码确认】**：
> `SerializerHelper.java:151` "Custom codec to allow serializing an item stack **without the upper bounds**."
> `SerializerHelper.java:155-159`：
> ```java
> Codec<ItemStack> OVERSIZED_ITEM_CODEC = Codec.lazyInitialized(() -> RecordCodecBuilder.create(instance -> instance.group(
>       ItemStack.ITEM_NON_AIR_CODEC.fieldOf("id").forGetter(ItemStack::getItemHolder),
>       ExtraCodecs.POSITIVE_INT.fieldOf("count").orElse(1).forGetter(ItemStack::getCount),
>       DataComponentPatch.CODEC.optionalFieldOf("components", DataComponentPatch.EMPTY).forGetter(ItemStack::getComponentsPatch)
> ).apply(instance, ItemStack::new)));
> ```
> **这对成本设计是决定性的**：用 `ItemStack` 当成本载体，会被 `ItemStack` 的 `count` 上限（64/99 那个数量级）以及"必须能塞进一个栈"的语义绑住。**成本要的不是"一个栈"，而是"N 个物品"**，两者语义不同。

---

## Q2. 物品标签用什么类型？

### 2.1 `TagKey.create(Registries.ITEM, ...)` 是 1.21.1 的标准写法【源码确认】

```java
// 参考模组\AppliedFlux\src\main\java\com\glodblock\github\appflux\util\AFTags.java:11
TagKey.create(Registries.ITEM, ResourceLocation.parse("c:ingots/insulating_resin"))
```
同一样式还有：
- `参考模组\Applied-Energistics-2\src\main\java\appeng\api\ids\AETags.java:87`
  `return TagKey.create(Registries.ITEM, ResourceLocation.parse(name));`
- `参考模组\Mekanism\src\api\java\mekanism\api\MekanismAPITags.java:245`
  `return TagKey.create(Registries.ITEM, rl(name));`
- `参考模组\Mekanism\src\main\java\mekanism\common\tile\machine\TileEntityOredictionificator.java:138`
  `BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag)).isPresent()`

注意 `ResourceLocation.parse(...)`（1.21 起，`new ResourceLocation(String)` 已不可用）。

### 2.2 `TagKey` 自带 Codec：`TagKey.codec(registryKey)`【源码确认】

```java
// 参考模组\Mekanism\src\api\java\mekanism\api\datamaps\chemical\ChemicalSolidTag.java:31
private static final Codec<TagKey<Item>> TAG_CODEC = TagKey.codec(Registries.ITEM);
```
更完整的用法（含 `RecordCodecBuilder` 字段化）：
```java
// 参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\crystalcatalyzer\recipe\CrystalCatalyzerOutput.java:121-124
public static final Codec<OfTag> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                TagKey.codec(BuiltInRegistries.ITEM.key()).fieldOf("tag").forGetter(OfTag::tag),
                Codec.INT.optionalFieldOf("count", 1).forGetter(OfTag::count))
        .apply(instance, OfTag::new));
```
其他同代用例：
- `参考模组\Applied-Energistics-2\src\main\java\appeng\recipes\transform\TransformCircumstance.java:32`
  `TagKey.codec(Registries.FLUID).fieldOf("tag")`
- `参考模组\Mekanism\src\main\java\mekanism\common\content\oredictionificator\OredictionificatorFilter.java:36`
  `.and(TagKey.codec(registryName).optionalFieldOf("filter")...)`

### 2.3 **`TagKey.codec` 的 JSON 形状是 `"c:ingots/iron"`（不带 `#`）**【源码确认】

这是最容易踩的一个坑：**同一个标签，三种 JSON 写法互不相同**。

| Codec | JSON 写法 | 证据 |
|---|---|---|
| `TagKey.codec(Registries.ITEM)` | `{"tag": "c:ingots/overload_alloy"}` | `CrystalCatalyzerOutput.java:122` 的字段名 `"tag"` + 实际 JSON `参考模组\...\data\ae2lt\recipe\clear_condensate.json:14` `"tag": "c:ingots/overload_alloy"` |
| `Ingredient.CODEC` | `{"tag": "c:dusts/redstone"}` / `{"item": "..."}` | `参考模组\AE2-Lightning-Tech-Reborn\src\main\resources\data\ae2lt\recipe\assembler\overload_processor.json:29` |
| `HolderSet` 类 Codec | `"#c:ingots/iron"`（**带 `#`**） | 见 2.4 |

### 2.4 `HolderSet<Item>` 是不是更合适？

**结论：对本场景不合适。**

`HolderSet` 的 Codec 存在（`RegistryCodecs.homogeneousList`），**【源码确认】**：
- `参考模组\Mekanism\src\api\java\mekanism\api\robit\RobitSkinSerializationHelper.java:40`
  `public static final Codec<HolderSet<RobitSkin>> LIST_CODEC = RegistryCodecs.homogeneousList(MekanismAPI.ROBIT_SKIN_REGISTRY_NAME, DIRECT_CODEC);`

它的 JSON 是**带 `#` 的标签字符串**这种"列表"语法，1.21.1 里典型出现在 `HolderSet<Biome>` / `HolderSet<Enchantment>` 位置，**【源码确认】**（同代模组数据文件）：
- `参考模组\OmniSequence-Transfinite\src\main\resources\data\molecularmanipulator\worldgen\structure\end_warp_ruin.json:3`
  `"biomes": "#minecraft:is_end",`
- `参考模组\Applied-Energistics-2\src\generated\resources\data\ae2\tags\item\metal_ingots.json:4`
  `"id": "#c:ingots/copper",`（标签内引用标签的 `#` 前缀语法）

**为什么不合适**：

1. **语义过宽**。`HolderSet` 表示"一组注册表对象"，可以内联写死一个 id 列表；而成本要的是"这个物品**或**这个标签"，二选一的**单一来源**。用 `HolderSet` 会让 JSON 出现 `["minecraft:iron_ingot", "minecraft:gold_ingot"]` 这种作者其实想要的"阵列"写法，**看起来更自由，实则把匹配语义搞成集合**——支付时到底扣哪个？歧义。
2. **必须 `RegistryOps`**。`HolderSet` 解析时要把标签就地解析成 `Holder` 列表，所以**调用方必须给带注册表的 Ops**。见 Q5 的坑。
3. **热重载语义**：`HolderSet.Named` 绑定的是**解析那一刻**的标签内容。数据包 `/reload` 之后，之前解析出来的 `HolderSet` 会变成**过期快照**——这一点在参考模组里被显式处理过，**【源码确认】**：
   `参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\overloadfactory\recipe\ReloadIngredientLookup.java:36-38`
   > "Unknown custom predicates may capture live tag holders. ... don't unfold them using **stale tags from the preceding reload**."
   同文件 `:17` 注释："Matches against this reload's **pending tags**, without binding or changing the global registries."

**`TagKey<Item>` 的优势**：它只是个 `(registry, location)` 的**纯值**，可安全跨 reload 缓存，**在支付的那一刻**再查当前标签内容。这才是成本该有的行为。

### 2.5 能不能直接写 `"#c:ingots/iron"` 字符串然后解析成 `TagKey`？

- 用 **`TagKey.codec(...)`**：**不行**，它吃的是**不带 `#`** 的 `"c:ingots/iron"`（证据见 2.3）。
- 用 **`Ingredient.CODEC`**：**不行**，它要对象 `{"tag": "..."}`（证据见 2.3）。
- 想要 `"#c:ingots/iron"` 裸字符串 → 那是 `HolderSet` 的写法（2.4），代价见上。

**如果你确实想支持 `"#c:ingots/iron"` 这种最省事的写法**，最干净的做法是**自己写一个小 Codec**（不依赖注册表），**【推测，但形状可靠】**：
```java
// 调研产物，尚未采纳
private static final Codec<TagKey<Item>> PREFIXED_TAG_CODEC =
        Codec.STRING.comapFlatMap(s -> s.startsWith("#")
                        ? ResourceLocation.read(s.substring(1)).map(rl -> TagKey.create(Registries.ITEM, rl))
                        : DataResult.error(() -> "标签必须以 # 开头: " + s),
                tag -> "#" + tag.location());
```

---

## Q3. 「物品 或 标签」的二选一怎么用 Codec 表达？

### 3.1 `Codec.either(...)` 的真实用法【源码确认】

1.21.1 里有现成的、几乎与本需求同构的实现——**AE2-Lightning-Tech-Reborn 的 `CrystalCatalyzerOutput`**，它就是"物品或标签"的二选一：

```java
// 参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\crystalcatalyzer\recipe\CrystalCatalyzerOutput.java:37-44
Codec<CrystalCatalyzerOutput> ITEM_OR_TAG_CODEC = Codec.either(OfTag.CODEC, ItemStack.STRICT_CODEC)
        .xmap(
                either -> either.map(tag -> (CrystalCatalyzerOutput) tag, OfItem::new),
                output -> switch (output) {
                    case OfTag tag -> Either.left(tag);
                    case OfItem item -> Either.right(item.stack());
                    case CrystalHarvestOutput ignored -> throw new IllegalArgumentException("Expected item or tag output");
                });
```
配套的 `OfTag.CODEC` 在 `:121-124`（见 2.2）。

**`Codec.either` 的语义**：解码时**先试左，失败再试右**，编码时按 `Either.left/right` 决定。它之所以能把"物品"和"标签"分开，是因为**两者必填字段名不同**（`"tag"` vs `"id"`），左试时若缺 `"tag"` 就失败、自动落到右。**设计成本 Codec 时要照抄这个前提：两个分支的判别字段必须不同名。**

其他同代 `Codec.either` 用例，**【源码确认】**：
- `参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\item\railgun\RailgunSettings.java:52`
  `Codec.either(CURRENT_CODEC, LEGACY_CODEC)`（**版本迁移**用法，正好对应"以后改成本格式"的场景）
- `参考模组\OmniSequence-Transfinite\src\main\java\com\atir\molecularmanipulator\research\ResearchCodecs.java:16`
  `Codec.either(Codec.STRING, Codec.LONG)` + `comapFlatMap`（**字符串或数字**双写兼容）

### 3.2 `Ingredient` 在 1.21.1 的 Codec 支持【源码确认，非常充分】

`Ingredient` **有** Codec，而且是 1.21.1 配方系统的标准入口：

| 字段 | 证据 |
|---|---|
| `Ingredient.CODEC` | `参考模组\AE2WirelessTerminalLibrary\src\main\java\de\mari_023\ae2wtlib\wut\recipe\UpgradeSerializer.java:16` |
| `Ingredient.CODEC_NONEMPTY` | `参考模组\Applied-Energistics-2\src\main\java\appeng\recipes\handlers\ChargerRecipe.java:35`、`MatterCannonAmmo.java:63` |
| `Ingredient.CONTENTS_STREAM_CODEC` | `MatterCannonAmmo.java:69`（网络侧） |
| `Ingredient.EMPTY` | `InscriberRecipe.java:175` |
| `CompoundIngredient.CODEC` | `MatterRecipeBridge.java:793` |

其 JSON 形状（数组 / item / tag 三种），**【源码确认】** `参考模组\AE2-Lightning-Tech-Reborn\src\main\resources\data\ae2lt\recipe\assembler\overload_processor.json`:
```json
"input_items": [
  { "amount": 4, "ingredient": { "item": "ae2lt:overload_circuit_board" } },
  { "amount": 4, "ingredient": { "tag": "c:dusts/redstone" } }
]
```

### 3.3 ⚠ **`Ingredient` 不适合做「成本」——两个致命原因**

**原因一：`Ingredient` 不带数量。**
`Ingredient` 只回答"这个栈符不符合"，`getItems()` 返回的 `ItemStack[]` 数量恒为 1（`ReloadIngredientLookup.java:42` `Ingredient.of(stacks.stream())`、`:55` `stacks.addAll(Arrays.asList(i.getItems()))`）。数量得**外挂**。

参考模组对此给了两种"外挂"答案，**都是现成的模板**：

**(a) AE2LT 的 `CountedIngredient`——与本需求最贴近，【源码确认】全量代码**：
```java
// 参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\lightning\CountedIngredient.java:12-31
public record CountedIngredient(Ingredient ingredient, int count) {
    private static final Codec<Integer> POSITIVE_COUNT_CODEC = Codec.intRange(1, Integer.MAX_VALUE);
    public static final MapCodec<CountedIngredient> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(CountedIngredient::ingredient),
                    POSITIVE_COUNT_CODEC.fieldOf("count").forGetter(CountedIngredient::count))
            .apply(instance, CountedIngredient::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, CountedIngredient> STREAM_CODEC = StreamCodec.composite(
            Ingredient.CONTENTS_STREAM_CODEC,
            CountedIngredient::ingredient,
            ByteBufCodecs.VAR_INT,
            CountedIngredient::count,
            CountedIngredient::new);

    public CountedIngredient {
        Objects.requireNonNull(ingredient, "ingredient");
        if (count <= 0) {
            throw new IllegalArgumentException("count must be positive");
        }
    }
}
```

**(b) NeoForge 的 `SizedIngredient`——官方现成类型，【源码确认】存在且有 Codec**：
- `参考模组\Mekanism\src\api\java\mekanism\api\recipes\ingredients\ItemStackIngredient.java:15`
  `import net.neoforged.neoforge.common.crafting.SizedIngredient;`
- `:25` 注释：`@implNote This is a wrapper around {@link SizedIngredient}`
- `:35` `public static final Codec<ItemStackIngredient> CODEC = SizedIngredient.FLAT_CODEC.xmap(...)`
- `:41` `public static final StreamCodec<RegistryFriendlyByteBuf, ItemStackIngredient> STREAM_CODEC = SizedIngredient.STREAM_CODEC...`

即 `SizedIngredient` 提供 **`FLAT_CODEC`**（数量与 ingredient 平铺在同一对象）和 **`STREAM_CODEC`**。
**【推测】** `FLAT_CODEC` 的 JSON 形状为 `{"ingredient": {...}, "count": N}` 平铺——因为 `MatterFabricationRecipe.java:197` 把 `CountedIngredient` 与 `Ingredient.CODEC_NONEMPTY.fieldOf("ingredient")` 并列使用，形制一致。**这一条建议 D 环用 `javap` 核验。**

**原因二：`Ingredient` 解析需要 `RegistryOps`，而本项目加载器用的是裸 `JsonOps`。**（详见 Q6 / 推荐方案）
证据：`MatterRecipeBridge.java:786` 解析 `Ingredient.CODEC_NONEMPTY` 时用的是 `level.registryAccess().createSerializationContext(JsonOps.INSTANCE)`，不是裸 `JsonOps`。

---

## Q4. 数量怎么表达？

### 4.1 `int` 够不够？

**对"成本"这个语义，`int` 够。** 理由：

1. **支付通道决定了上限**。成本最终要被"从背包/ME 网络扣掉"，而扣除的单位是物品个数。本项目 `Payments` 明确"不做部分支付、整单成功"，**【源码确认】**
   `void-core\src\main\java\dev\voidcore\logic\Payments.java:19`
   > "规则：**不做部分支付** —— 任一材料不足就整体失败"
   `int` 的 21 亿上限远超任何合理的升级材料需求。

2. **同代模组在"配方成本"场景就是用 `int`**，**【源码确认】**：
   - `CountedIngredient.java:12` → `int count`
   - `CountedIngredient.java:13` → `Codec.intRange(1, Integer.MAX_VALUE)`
   - 网络侧 `:21` → `ByteBufCodecs.VAR_INT`（**变长编码，1 字节起步，省带宽**）

3. **数据包作者可读性**。JSON 里写 `"count": 100000000000` 对整合包作者毫无意义。

### 4.2 需不需要 `long`（考虑后期大数值）？

**成本本身不需要**；但如果你想要"防手滑"的上界校验，可以像 Mekanism 一样**用 `long` 做校验层**而**保留 `int` 做存储**：

**【源码确认】** `参考模组\Mekanism\src\api\java\mekanism\api\recipes\ingredients\ChemicalStackIngredient.java`
- `:95` `private final long amount;`
- `:60` `SerializerHelper.POSITIVE_LONG_CODEC.fieldOf("amount")`
- `:70` `ByteBufCodecs.VAR_LONG, ChemicalStackIngredient::amount,`
- `:98` `if (amount <= 0) { ... }`

**但注意**：Mekanism 用 `long` 是因为**化学品（mB 流体/气体）的数量真的会到 10^9 量级**。**物品**没有这个需求——`ItemStack.getCount()` 本身就是 `int`，而且有上限（见 1.4 的 `OVERSIZED_ITEM_CODEC` "without the upper bounds"）。

**建议**：成本字段用 `int` + `Codec.intRange(1, 1_000_000)` 之类的**显式上界**，把"整合包作者手滑多打几个 0"变成**加载期报错**，而不是运行期的诡异行为。

### 4.3 AE2 的 `KeyCounter` 用的是什么？

**【源码确认】`long`。**

- `参考模组\Applied-Energistics-2\src\main\java\appeng\api\stacks\KeyCounter.java:46`
  `public final class KeyCounter implements Iterable<Object2LongMap.Entry<AEKey>> {`
- `:37` `import it.unimi.dsi.fastutil.objects.Object2LongMap;`
- `:48` `private final Reference2ObjectMap<Object, VariantCounter> lists = new Reference2ObjectOpenHashMap<>();`

**为什么是 `long`**：`KeyCounter` 是**整个 ME 网络的库存总量**（"网络里有多少个铁锭"），不是"一条配方的成本"。库存可以累积到天文数字。
同源证据：`参考模组\Applied-Energistics-2\src\main\java\appeng\api\storage\MEStorage.java:114`
`static void checkPreconditions(AEKey what, long amount, Actionable mode, IActionSource source)`
—— **AE2 的 storage API 全线用 `long amount`**。

> **结论**：`KeyCounter` 是**库存**语义（long），`CountedIngredient` 是**成本**语义（int）。**照抄 `CountedIngredient`，不要照抄 `KeyCounter`。**

---

## Q5. 现有 `CoreLink` 怎么做 Codec？（项目内范例）

**【源码确认】整个文件只有 33 行，`void-core\src\main\java\dev\voidcore\logic\CoreLink.java:22-32`：**

```java
public record CoreLink(ResourceKey<Level> dimension, BlockPos pos) {

    public static final Codec<CoreLink> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dim").forGetter(CoreLink::dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(CoreLink::pos)
    ).apply(i, CoreLink::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, CoreLink> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), CoreLink::dimension,
            BlockPos.STREAM_CODEC, CoreLink::pos,
            CoreLink::new);
}
```

逐条回答任务的问题：

| 问题 | 答案 |
|---|---|
| 用 `RecordCodecBuilder` 吗？ | **是**，`CODEC` 由 `RecordCodecBuilder.create(...).group(...).apply(...)` 生成（`:24-27`） |
| 有 `StreamCodec` 吗？ | **有**，`StreamCodec.composite(...)`，泛型 `<RegistryFriendlyByteBuf, CoreLink>`（`:29-32`） |
| 是项目里唯一的自定义 Codec 范例吗？ | **不是唯一，但是最早/最简的一个**。另一个是 `UpgradeNodeCodec`（`void-core\src\main\java\dev\voidcore\upgrade\UpgradeNodeCodec.java`，351 行，含大量注释与手工字节层）。任务描述里说"唯一"已不准确——**成本 Codec 应当以 `CoreLink` 为形（简短、`RecordCodecBuilder` + `StreamCodec.composite`），以 `UpgradeNodeCodec` 为神（非法值报错不兜底、长度上限、注释写清理由）** |
| 挂到哪？ | 数据组件，`void-core\src\main\java\dev\voidcore\registry\ModDataComponents.java:26-30`：`.persistent(CoreLink.CODEC).networkSynchronized(CoreLink.STREAM_CODEC)` |

### `UpgradeNodeCodec` 里对成本 Codec 有约束力的设计约定【源码确认】

1. **非法枚举值必须报错，不能静默兜底**（`:52-54`, `:259-265`）：
   > "静默兜底会让「作者拼错一个字符」变成「节点换了形状/节奏」这类只在玩法上体现、日志里什么都看不到的问题。"
   → 成本 Codec 里"物品 id 写错"也必须**报错**，不能解析成 `ItemStack.EMPTY`。

2. **网络侧列表长度必须设上限**（`:232-233`, `:331-337`）：
   `MAX_LIST_SIZE = 4096`，超限抛 `DecoderException`。
   → `UpgradeCost` 的 items 列表解码时**同样要有上限**。

3. **`id` 不从 JSON 读、由路径注入**（`:198-222` `codecWithId`）—— 成本不需要，但要知道这个模式存在。

### ⚠ Q5 最大的发现：项目用裸 `JsonOps`，`CoreLink` 能过是因为它"不需要注册表"

**【源码确认】** `void-core\src\main\java\dev\voidcore\upgrade\UpgradeNodeLoader.java:92`
```java
var result = UpgradeNodeCodec.codecWithId(nodeId).parse(JsonOps.INSTANCE, json);
```

`JsonOps.INSTANCE` 是**没有注册表**的 Ops。当前能跑通，纯粹因为 `UpgradeNode` 的字段全是 `String` / `int` / `boolean` / `List<String>`（`UpgradeNode.java:52-67`）——**没有一个字段需要反查注册表**。

`CoreLink` 的 `ResourceKey.codec(Registries.DIMENSION)` 和 `BlockPos.CODEC` 也**不需要注册表**（前者只存 `ResourceKey` 的值不解析目标，后者是三个 int），所以它在**数据组件持久化**场景（存档走 `NbtOps`+`RegistryOps`，由 `DataComponentType` 框架提供）没问题。

**但成本一旦用 `ItemStack.CODEC` / `Ingredient.CODEC` / `HolderSet`，裸 `JsonOps` 会失败或解析不出标签。** 这是本调研的**头号坑**（详见 Q6 与推荐方案）。

---

## Q6. 整合包作者怎么替换成本？

### 6.1 `neoforge:conditions` 的 JSON 形状【源码确认】

条件写在 JSON 顶层的 `"neoforge:conditions"` 数组里：

```json
// 参考模组\AE2-Lightning-Tech-Reborn\src\main\resources\data\ae2lt\recipe\assembler\overload_processor.json:2-11
"neoforge:conditions": [
  { "type": "extendedae:config", "config_id": "assembler_circuit" },
  { "type": "neoforge:mod_loaded", "modid": "extendedae" }
]
```

嵌套取反的写法，**【源码确认】** `参考模组\AE2-Lightning-Tech-Reborn\src\test\java\com\moakiee\ae2lt\recipe\SiliconBlockCompatibilityContractTest.java:57-62`：
```java
JsonObject not = recipe.getAsJsonArray("neoforge:conditions").get(0).getAsJsonObject();
JsonObject loaded = not.getAsJsonObject("value");
assertEquals("neoforge:not", not.get("type").getAsString());
assertEquals("neoforge:mod_loaded", loaded.get("type").getAsString());
assertEquals("extendedae", loaded.get("modid").getAsString());
```
即 `{"type": "neoforge:not", "value": {"type": "neoforge:mod_loaded", "modid": "extendedae"}}`。

**可用的条件类型（Java 侧类名，【源码确认】）**：
- `ModLoadedCondition` — `参考模组\Mekanism\src\datagen\main\java\mekanism\common\recipe\compat\CompatRecipeProvider.java:19`
- `NotCondition` — `BWGRecipeProvider.java:29`、`MatterCannonAmmo.java:45`
- `AndCondition` — `CompatRecipeProvider.java:17`
- `TagEmptyCondition` — `BWGRecipeProvider.java:30`、`MatterCannonAmmo.java:46`
- `ICondition` / `ICondition.IContext` — `MatterCannonAmmo` 同族；`参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\overloadfactory\recipe\ReloadIngredientLookup.java:19`

`ICondition.IContext` 的可调用成员，**【源码确认】** `ReloadIngredientLookup.java:53`：
```java
context.getTag(tag).forEach(holder -> stacks.add(new ItemStack(holder)));
```
→ `IContext.getTag(TagKey<T>)` 返回 Iterable/HolderSet，**这就是"按本次 reload 的待定标签求值"的入口**。

### 6.2 `ConditionalOps` 怎么工作 —— **它不是你能 new 出来的类**

**【源码确认，关键】** 语料里 `ConditionalOps` 只出现 1 次，且**不是直接构造**，而是通过 NeoForge 基类的 **protected 方法** `makeConditionalOps()` 获得：

```java
// 参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\mixin\InscriberProcessorRecipeLoaderMixin.java:20-27
@Mixin(value = RecipeManager.class, priority = 1088)
public abstract class InscriberProcessorRecipeLoaderMixin extends ContextAwareReloadListener {   // ← 关键：继承
    @Inject(method = "apply(...)V", at = @At("HEAD"))
    private void ae2lt$deriveBeforeRecipeScripts(...) {
        InscriberProcessorRecipeLoader.addRecipes(recipes, makeConditionalOps(), getContext());  // ← 关键
    }
}
```
消费端签名，**【源码确认】** `参考模组\AE2-Lightning-Tech-Reborn\src\main\java\com\moakiee\ae2lt\machine\overloadfactory\recipe\InscriberProcessorRecipeLoader.java:22-23`：
```java
public static void addRecipes(Map<ResourceLocation, JsonElement> json, DynamicOps<JsonElement> ops,
        ICondition.IContext context) {
```

**所以 `ConditionalOps` 的机制是【推测，但有据】**：
`makeConditionalOps()` 返回一个**包了条件判断的 `DynamicOps<JsonElement>`**。当 Codec 从 JSON 解码到一个带 `"neoforge:conditions"` 的对象时，这个 Ops 会先让 `IContext` 求值条件：
- 条件**通过** → 正常解码；
- 条件**不通过** → 让解码"失败/跳过"，于是该 JSON 元素**不进入结果**（对数组而言就是被剔除）。

这一点与 NeoForge 官方配方加载器的行为一致（条件不满足的配方被静默丢弃）。**具体到"失败"的表示形式（返回错误 vs 返回空），我未读到源码，标记 UNVERIFIED。**

### 6.3 能不能让数据包按条件禁用/替换某个升级的成本？

**分两个层面回答，这部分是本报告最重要的结论之一。**

#### 层面 A：**原版/NeoForge 的配方加载器** → 能，开箱即用
条件由**加载器**负责求值。只要用 `ContextAwareReloadListener.makeConditionalOps()`，作者在 JSON 里写 `"neoforge:conditions"` 就会被尊重。

#### 层面 B：**本项目的 `UpgradeNodeLoader`** → **当前不能**

**【源码确认】** `void-core\src\main\java\dev\voidcore\upgrade\UpgradeNodeLoader.java:50-51`
```java
public final class UpgradeNodeLoader
        extends SimplePreparableReloadListener<UpgradeNodeLoader.Prepared> {
```
它继承的是**原版** `SimplePreparableReloadListener`，**不是** NeoForge 的 `ContextAwareReloadListener`。它：
- **没有** `makeConditionalOps()`（`:92` 用的是裸 `JsonOps.INSTANCE`）；
- **没有** `getContext()`。

**后果**：整合包作者在升级节点 JSON 里写
```json
"neoforge:conditions": [ { "type": "neoforge:mod_loaded", "modid": "mekanism" } ]
```
会在**两个层面同时失效**：
1. **不会被求值**——`UpgradeNodeCodec.CODEC` 里没有这个字段，未知字段被忽略（`UpgradeNodeCodec.java:62` 注释："未知 JSON 字段由 Codec 默认忽略"），于是"条件不满足也该禁用"变成"照常加载"；
2. **更糟**：如果作者的本意是"装了 Mekanism 才用这套贵的成本"，条件失效会导致**在没装 Mekanism 的整合包里，升级照样要 Mekanism 的物品**——直接卡死进度。

#### 层面 C：替换成本的**实际可行**路径（不依赖 conditions）

**【源码确认】** 项目已有一条**天然可用**的覆盖机制：数据包按文件名覆盖，由 MC 自己决定优先级。`UpgradeNodeLoader.java:40-43`：
> "`ResourceManager#listResources` 返回的是**合并后**的结果：高优先级包覆盖低优先级包的同名文件，所以「谁生效」由 MC 自己决定…… 同 id 只会出现一次。"

**所以整合包作者替换成本的正确姿势是**：
```
data/voidcore/voidcore/upgrade_node/bandwidth.json   ← 整份替换（同路径同文件名）
```
代价是**必须整份复制**节点定义，而不能只改 `costs` 一段。

**若要支持"只打补丁"**，需要 `UpgradeCost` 支持 `replace: true` / 合并语义，或在加载器里做多来源合并——这是**设计决策**，不在本次调研范围。

### 6.4 【推测】让条件生效的最小改造方向

`AddReloadListenerEvent` 是项目已有的挂载点，**【源码确认】** `void-core\src\main\java\dev\voidcore\VoidCore.java:117-118`：
```java
NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) ->
        event.addListener(new UpgradeNodeLoader()));
```

**【推测，需 D 环核验】** 该事件在 1.21.1 NeoForge 上应能提供 `getRegistryAccess()`（AE2 的 `TransformLogic.onReloadServerResources(AddReloadListenerEvent e)` 用它做 reload 相关工作，`参考模组\Applied-Energistics-2\src\main\java\appeng\recipes\transform\TransformLogic.java:188`）。若成立，则：

- 想让 **`ItemStack.CODEC` / `Ingredient`** 能解析 → 需要 `RegistryOps`：把 `:92` 的 `JsonOps.INSTANCE` 换成 `RegistryOps.create(JsonOps.INSTANCE, registryAccess)` 或 `registryAccess.createSerializationContext(JsonOps.INSTANCE)`（后者是 1.21.1 的写法，71 处证据）。
- 想让 **`neoforge:conditions`** 生效 → 需要让 `UpgradeNodeLoader` 变成 `ContextAwareReloadListener` 的子类（照抄 `InscriberProcessorRecipeLoaderMixin.java:21` 的继承关系），或在 `apply()` 里手工取条件数组并自行求值。

**这两条都是"改 B 环骨架/入口类"级别的改动，超出 C 环权限**，需交回主代理裁决。

---

## 推荐方案：`UpgradeCost` 应该怎么写

### 7.1 三条硬约束（来自上面的证据）

1. **不能靠 `ItemStack` 当载体**。成本的语义是"N 个某物"，不是"一个栈"。`ItemStack` 的 `count` 有上限（`SerializerHelper.java:151-159` 专门绕开），且带组件后必须 `RegistryOps`。
2. **不能让解析依赖注册表**。项目加载器是裸 `JsonOps.INSTANCE`（`UpgradeNodeLoader.java:92`），一旦引入注册表依赖就要改入口类（B 环权限）。
3. **非法值必须报错**。这是项目既定约定（`UpgradeNodeCodec.java:259-265`）。

→ 满足这三条的唯一稳妥解：**把成本解析成"纯值"（`ResourceLocation` + `int`），把"这个 id 到底是物品还是标签"用两种 JSON 字段名区分，标签内容留到支付那一刻再查。**

### 7.2 推荐的数据结构

```java
// 调研产物，尚未采纳。放 dev.voidcore.logic（与 CoreLink / UpgradeCost 同包）
package dev.voidcore.logic;

import java.util.List;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

// 注：下面用 Either.left/right 的全限定写法是为了少 import，
// 实际写代码时按 CoreLink 的风格直接 import com.mojang.datafixers.util.Either。

/**
 * 一条材料需求：一个物品、或一个物品标签，二选一，外加数量。
 *
 * <p><b>为什么不用 ItemStack</b>：ItemStack 的 count 有上限（Mekanism 为此另写了
 * OVERSIZED_ITEM_CODEC 绕开），且带组件后 Codec 需要 RegistryOps；
 * 成本只需要「哪个东西 + 多少个」，不需要组件。</p>
 *
 * <p><b>为什么解析阶段不碰注册表</b>：UpgradeNodeLoader 用裸 JsonOps.INSTANCE
 * （UpgradeNodeLoader.java:92），解析时拿不到 RegistryAccess。所以这里只存
 * ResourceLocation，把「物品是否存在」「标签内容是什么」推迟到支付时。</p>
 */
public record CostStack(
        /** {"item": "minecraft:iron_ingot"} —— 与 tag 互斥 */
        ResourceLocation itemId,
        /** {"tag": "c:ingots/iron"} —— 与 item 互斥；注意不带 # 前缀（TagKey.codec 的约定） */
        ResourceLocation tagId,
        int count) {

    /** 数量上界：把「整合包作者多打几个 0」变成加载期报错，而不是运行期怪现象。 */
    private static final int MAX_COUNT = 1_000_000;

    private static final Codec<CostStack> ITEM_CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.fieldOf("item").forGetter(CostStack::itemId),
            Codec.intRange(1, MAX_COUNT).optionalFieldOf("count", 1).forGetter(CostStack::count)
    ).apply(i, (id, n) -> new CostStack(id, null, n)));

    private static final Codec<CostStack> TAG_CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.fieldOf("tag").forGetter(CostStack::tagId),
            Codec.intRange(1, MAX_COUNT).optionalFieldOf("count", 1).forGetter(CostStack::count)
    ).apply(i, (id, n) -> new CostStack(null, id, n)));

    /**
     * 二选一：两个分支的判别字段名不同（"item" vs "tag"），
     * 正是 Codec.either 能区分的前提 —— 见 CrystalCatalyzerOutput.java:37-44。
     */
    public static final Codec<CostStack> CODEC =
            Codec.either(ITEM_CODEC, TAG_CODEC).xmap(
                    e -> e.map(l -> l, r -> r),
                    c -> c.itemId() != null ? com.mojang.datafixers.util.Either.left(c)
                                            : com.mojang.datafixers.util.Either.right(c));

    public CostStack {
        if ((itemId == null) == (tagId == null)) {
            throw new IllegalArgumentException("voidcore: 成本条目必须二者其一（item 或 tag）");
        }
        if (count <= 0 || count > MAX_COUNT) {
            throw new IllegalArgumentException("voidcore: 成本数量越界: " + count);
        }
    }

    public boolean isTag() {
        return tagId != null;
    }

    /** 支付时调用：把标签展开成当前（本次 reload 之后）的物品集合。 */
    public List<Item> resolveItems() {
        if (itemId != null) {
            Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(itemId);
            return item == null ? List.of() : List.of(item);
        }
        TagKey<Item> tag = TagKey.create(Registries.ITEM, tagId);
        // 与 CrystalCatalyzerOutput.java:134 同一种查法，服务端可用
        var holders = net.minecraft.core.registries.BuiltInRegistries.ITEM.getTag(tag);
        return holders.map(hs -> hs.stream().map(h -> h.value()).toList()).orElse(List.of());
    }
}
```

`UpgradeCost` 本体：

```java
// 调研产物，尚未采纳。改造现有的 dev.voidcore.logic.UpgradeCost（当前是 List<ItemStack>）
public record UpgradeCost(List<CostStack> items) {

    public static final Codec<UpgradeCost> CODEC = RecordCodecBuilder.create(i -> i.group(
            // 上限清单，防止恶意/损坏数据包塞进巨量条目（照 UpgradeNodeCodec.MAX_LIST_SIZE 的约定）
            CostStack.CODEC.listOf(0, 64).fieldOf("items").forGetter(UpgradeCost::items)
    ).apply(i, UpgradeCost::new));

    public UpgradeCost {
        items = List.copyOf(items);
    }

    public static UpgradeCost free() {
        return new UpgradeCost(List.of());
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }
}
```

**对应的 JSON（给整合包作者看的形状）**：
```json
"costs": [
  {
    "items": [
      { "item": "minecraft:iron_ingot", "count": 16 },
      { "tag":  "c:ingots/iron",        "count": 8  }
    ]
  }
]
```

### 7.3 为什么不用 `Ingredient` / `SizedIngredient`（明确记录否决理由）

| 候选 | 否决理由 |
|---|---|
| `Ingredient.CODEC_NONEMPTY` | ①不带数量（`CountedIngredient.java` 要外挂 `count`）；②解析需 `RegistryOps`（`MatterRecipeBridge.java:786`），与 `UpgradeNodeLoader.java:92` 的裸 `JsonOps` 冲突 |
| `SizedIngredient.FLAT_CODEC` | 同上第②条；且它是 NeoForge 的 **crafting** 概念，会把本项目的成本语义绑到 `Ingredient`（含 custom ingredient/谓词）上，**成本不需要谓词** |
| `HolderSet<Item>` | ①语义是"一组"，不是"一源"；②必须 `RegistryOps`；③`HolderSet.Named` 会捕获解析时刻的标签快照，`/reload` 后过期（`ReloadIngredientLookup.java:17,36-38` 明确处理过这个坑） |
| `ItemStack` | ①`count` 上限；②带组件需 `RegistryOps`；③与现有"只按 item+count 匹配、不看组件"的约定冲突（`Payments.java:20`、`UpgradeCost.java:9-10`） |

**保留 `ItemStack` 唯一合理的场合**：如果将来要支持"成本带附魔书/自定义组件"（如"一个带特定附魔的钻石镐"），那时才需要 `ItemStack.CODEC` + `RegistryOps`，按 `CoreLink` 的 `RecordCodecBuilder` 形制另开一个分支即可——`Codec.either` 天然支持这种扩展（参考 `RailgunSettings.java:52` 的 `Codec.either(CURRENT, LEGACY)` 模式）。

### 7.4 分组组织建议

`CoreLink` 的风格是**一个文件两个 Codec（`CODEC` + `STREAM_CODEC`）**，`UpgradeNodeCodec` 的风格是把 Codec 从 record 里**提出来单独放**。成本建议：

- `CostStack.java`（新）：`CODEC` 放 record 内（简单，2 字段，学 `CoreLink`）；
- `UpgradeCost.java`（改）：`items` 的 `listOf` 上界写在这里，学 `UpgradeNodeCodec.MAX_LIST_SIZE`；
- **`STREAM_CODEC` 先不写**。理由：成本目前只用于服务端判定（`Payments.pay` 是服务端），客户端 GUI 若要显示材料，应走 `UpgradeTreeSyncPayload` 那层**独立协议**而不是直接发 `UpgradeCost`——这正是 `UpgradeTreeSyncPayload.java:18-27` 已经确立的"协议与内部模型解耦"原则。

---

## 8. 待核验清单（交 D 环 / 主代理）

| # | 事项 | 怎么验 |
|---|---|---|
| U1 | `ItemStack.CODEC` / `STREAM_CODEC` 在 MC 源码中的**确切定义行号** | 解压 `neoforge-21.1.249-sources.jar`，查 `net/minecraft/world/item/ItemStack.java`（本轮无 shell，未做） |
| U2 | `ItemStack.CODEC` 是否**无条件**可被裸 `JsonOps` 使用（无组件时） | `AECodecsTest.java:38` 是间接证据，非定论 |
| U3 | `SizedIngredient.FLAT_CODEC` 的 JSON 形状（`{"ingredient":...,"count":N}` 还是别的） | `javap -p` 或解压 neoforge sources 查 `SizedIngredient` |
| U4 | `ConditionalOps` 在条件不满足时的**具体表示**（错误 vs 空值） | 解压 neoforge `common/conditions/ConditionalOps.java` |
| U5 | `AddReloadListenerEvent` 在 21.1.249 是否提供 `getRegistryAccess()` | 解压 neoforge sources 查 `AddReloadListenerEvent` |
| U6 | `BuiltInRegistries.ITEM.getTag(TagKey)` 在**客户端**是否可用（GUI 若需展开标签） | 同上；`CrystalCatalyzerOutput.java:134` 只在服务端路径用过 |
| U7 | `ContextAwareReloadListener` 是否可直接实例化（而非只能继承） | 同上 |

---

## 9. 一页速查

| 问题 | 结论 | 关键证据 |
|---|---|---|
| Q1 `ItemStack` Codec | `CODEC`=持久化需 `RegistryOps`（带组件时）；`STREAM_CODEC`=网络，强制 `RegistryFriendlyByteBuf` | `AEItemKey.java:251`、`TrashCanBlockEntity.java:67`、`AECodecsTest.java:38` |
| Q2 物品标签 | 用 `TagKey<Item>` + `TagKey.codec(Registries.ITEM)`；JSON 写 `"c:ingots/iron"`（**不带 #**，且是 `c:` 不是 `c:`） | `AFTags.java:11`、`ChemicalSolidTag.java:31`、`CrystalCatalyzerOutput.java:122` |
| Q3 物品或标签 | `Codec.either(itemCodec, tagCodec)`，两分支判别字段名必须不同；`Ingredient` 不带数量且需 RegistryOps，否决 | `CrystalCatalyzerOutput.java:37-44`、`CountedIngredient.java:12-23` |
| Q4 数量 | `int` + `intRange` 上界即可；`long` 是 AE2 **库存**语义（`KeyCounter`），不是成本语义 | `CountedIngredient.java:13`、`KeyCounter.java:46`、`ChemicalStackIngredient.java:95` |
| Q5 `CoreLink` 范例 | `RecordCodecBuilder.create(...)` + `StreamCodec.composite(...)`，挂 `DataComponentType` | `CoreLink.java:24-32`、`ModDataComponents.java:26-30` |
| Q6 整合包替换 | `neoforge:conditions` 存在且成熟，但**本项目加载器不认**（继承 `SimplePreparableReloadListener`，用裸 `JsonOps`）；当前唯一可用替换手段是**同名文件整份覆盖** | `overload_processor.json:2-11`、`InscriberProcessorRecipeLoaderMixin.java:21`、`UpgradeNodeLoader.java:50,92` |

**最大的坑（一句话）**：`UpgradeNodeLoader` 用裸 `JsonOps.INSTANCE`（`UpgradeNodeLoader.java:92`），所以任何"看起来最省事"的方案（`ItemStack.CODEC`、`Ingredient`、`HolderSet`）都会在**加载期**因拿不到注册表而失败；`UpgradeCost` 必须退化成"`ResourceLocation` + `int`"的纯值，把注册表查询推迟到支付时刻。
