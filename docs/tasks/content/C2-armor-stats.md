# C2 — 装甲材质数值（P0）

> **状态**：⬜ 未开始 ｜ **工作量**：小 ｜ **优先级**：P0（功能缺陷）
> **⚠️ 动手前必须先跟用户确认装甲定位**
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

四件甲不再「裸奔」——当前防御、韧性、击退抗性全是 0。

---

## 现状（实测）

`src/main/java/dev/voidcore/registry/ModArmorMaterials.java:59-70`：

```java
REGISTER.register("void_armor", () -> new ArmorMaterial(
    Map.of(
        ArmorItem.Type.HELMET, 0,
        ArmorItem.Type.CHESTPLATE, 0,
        ArmorItem.Type.LEGGINGS, 0,
        ArmorItem.Type.BOOTS, 0),
    0,                              // 韧性
    SoundEvents.ARMOR_EQUIP_GENERIC,
    () -> Ingredient.EMPTY,
    List.of(new ArmorMaterial.Layer(...)),
    0.0F,                           // 击退抗性
    0.0F));
```

**四件甲防御 0、韧性 0、击退抗性 0。**

免伤完全靠 `armor/VoidArmorEvents.java:89` 把伤害归零。

**风险**：一旦事件漏判某个伤害类型，玩家就是裸奔。

---

## ⚠️ 必须先做设计决策

**问用户**：虚空装甲的定位是什么？

| 方案 | 含义 | 做法 |
|---|---|---|
| **A. 完全免伤** | 穿齐四件就免疫一切伤害 | 防御值可保持 0，但要确保事件覆盖**全部**伤害类型；需要逐条核对伤害类型列表 |
| **B. 高防御 + 部分免伤** | 像钻石甲一样有防御值，特殊伤害再免 | 给合理防御值（参考钻石 20/8/0，下界合金 20/8/3），事件只处理特殊伤害 |
| **C. 折中** | 有防御值，且事件覆盖常见伤害 | 两者都做 |

**不确认就动手，做出来的东西可能完全不是用户要的。**

---

## 必读文件

```
src/main/java/dev/voidcore/registry/ModArmorMaterials.java     :55-71 材质定义
src/main/java/dev/voidcore/armor/VoidArmorEvents.java          免伤逻辑（:89 附近）
src/main/java/dev/voidcore/armor/VoidArmorItem.java            装甲物品
src/main/java/dev/voidcore/armor/VoidArmorService.java         装甲服务
src/main/java/dev/voidcore/armor/VoidArmorModules.java         4 个模块
```

---

## 改造要求

### 若选方案 A（完全免伤）

1. 读 `VoidArmorEvents` 搞清现在覆盖了哪些伤害类型
2. 列出 MC 1.21.1 的全部伤害类型（`DamageTypes`）
3. 逐条核对：哪些被免伤、哪些漏了
4. 补全漏掉的
5. 防御值保持 0 是合理的（因为靠事件免伤）

### 若选方案 B（高防御）

1. 给防御值。参考：
   - 皮革 7 / 铁 15 / 钻石 20 / 下界合金 20
   - 韧性：钻石 8 / 下界合金 12
   - 击退抗性：下界合金 3
2. 事件只处理特殊伤害（如虚空伤害、坠落）
3. 确认防御值不会让玩家过强

---

## 验收标准

- [ ] 玩家穿全套甲后，面对各类伤害有明确表现（不裸奔）
- [ ] 若选 A：伤害类型核对表完整，无遗漏
- [ ] 若选 B：防御值合理，不破坏平衡
- [ ] `mc_gradle build` 通过

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 事件免伤的漏洞 | 某些伤害类型可能绕过 `LivingIncomingDamageEvent`（如 `/kill`、虚空伤害） |
| `Ingredient.EMPTY` | 当前用空原料，意味着**不能用铁锭修复**。这是有意的（避免困惑），不要改 |
| 不要顺手改 A4 | 装甲层贴图是另一个任务（A4），本任务只改数值 |
