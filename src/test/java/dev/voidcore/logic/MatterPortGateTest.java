package dev.voidcore.logic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 物质转化端口研究门槛与供料通道判定的纯逻辑测试（零 Minecraft 依赖）。
 *
 * <p>锁住：① 普通节点永不因端口门槛被拦；② 三个端口节点要求有效端口；
 * ③ 化学品通道在没装 Mekanism 时关闭；④ 未知物态/未知时代一律关闭；
 * ⑤ 时代Ⅰ 的三类输入旧解锁回退原样保留；⑥ 端口物品不可当燃料、
 * 放射性化学品必须同时满足 {@code nuclear_input}。</p>
 */
@DisplayName("物质转化端口门槛")
class MatterPortGateTest {

    @Test
    @DisplayName("只有三个端口节点被识别为研究节点")
    void researchNodeClassification() {
        assertTrue(MatterPortGate.isResearchNode(MatterPortGate.NODE_ITEM));
        assertTrue(MatterPortGate.isResearchNode(MatterPortGate.NODE_FLUID));
        assertTrue(MatterPortGate.isResearchNode(MatterPortGate.NODE_CHEMICAL));
        assertFalse(MatterPortGate.isResearchNode("ae_extract"));
        assertFalse(MatterPortGate.isResearchNode("fluid_input"));
        assertFalse(MatterPortGate.isResearchNode(null));
        assertFalse(MatterPortGate.isResearchNode(""));
    }

    @Test
    @DisplayName("普通节点不受端口门槛影响")
    void normalNodesUnaffected() {
        assertTrue(MatterPortGate.researchAllowed("ae_extract", false, false));
        assertTrue(MatterPortGate.researchAllowed("bandwidth", false, false));
        assertTrue(MatterPortGate.researchAllowed(null, false, false));
    }

    @Test
    @DisplayName("端口节点必须有有效端口")
    void portNodesRequirePort() {
        assertFalse(MatterPortGate.researchAllowed(MatterPortGate.NODE_ITEM, false, true));
        assertFalse(MatterPortGate.researchAllowed(MatterPortGate.NODE_FLUID, false, true));
        assertFalse(MatterPortGate.researchAllowed(MatterPortGate.NODE_CHEMICAL, false, true));
        assertTrue(MatterPortGate.researchAllowed(MatterPortGate.NODE_ITEM, true, false));
        assertTrue(MatterPortGate.researchAllowed(MatterPortGate.NODE_FLUID, true, false));
    }

    @Test
    @DisplayName("化学品节点另外要求 Mekanism")
    void chemicalRequiresMekanism() {
        assertFalse(MatterPortGate.researchAllowed(MatterPortGate.NODE_CHEMICAL, true, false));
        assertTrue(MatterPortGate.researchAllowed(MatterPortGate.NODE_CHEMICAL, true, true));
    }

    @Test
    @DisplayName("供料通道：端口 + 旧解锁 + 新研究缺一不可")
    void channelRequiresAllConditions() {
        assertTrue(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.ITEM, true, true, true, false));
        assertFalse(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.ITEM, false, true, true, true));
        assertFalse(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.ITEM, true, false, true, true));
        assertFalse(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.ITEM, true, true, false, true));
    }

    @Test
    @DisplayName("化学品通道需 Mekanism，未知物态关闭")
    void chemicalChannelAndUnknownState() {
        assertFalse(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.CHEMICAL, true, true, true, false));
        assertTrue(MatterPortGate.channelAccepts(
                MatterPortGate.Channel.CHEMICAL, true, true, true, true));
        assertFalse(MatterPortGate.channelAccepts(null, true, true, true, true));
    }

    @Test
    @DisplayName("核废料在化学品通道之上另需 nuclear_input")
    void nuclearWasteNeedsNuclearInput() {
        assertFalse(MatterPortGate.nuclearWasteAccepts(true, false));
        assertTrue(MatterPortGate.nuclearWasteAccepts(true, true));
        assertFalse(MatterPortGate.nuclearWasteAccepts(false, true));
    }

    @Test
    @DisplayName("旧解锁前置只对对应端口节点放行")
    void legacyPrerequisiteMapping() {
        assertTrue(MatterPortGate.acceptsLegacyPrerequisite(MatterPortGate.NODE_ITEM, "ae_extract"));
        assertTrue(MatterPortGate.acceptsLegacyPrerequisite(MatterPortGate.NODE_FLUID, "fluid_input"));
        assertTrue(MatterPortGate.acceptsLegacyPrerequisite(MatterPortGate.NODE_CHEMICAL, "chemical_input"));
        assertFalse(MatterPortGate.acceptsLegacyPrerequisite(MatterPortGate.NODE_ITEM, "fluid_input"));
        assertFalse(MatterPortGate.acceptsLegacyPrerequisite("ae_extract", "ae_extract"));
    }

    @Test
    @DisplayName("时代Ⅰ照旧：不要求端口，旧解锁规则原样生效")
    void legacyEraKeepsOldUnlockBehaviour() {
        assertFalse(MatterPortGate.eraEnforcesPort(1));
        assertTrue(MatterPortGate.eraEnforcesPort(2));
        assertTrue(MatterPortGate.eraEnforcesPort(3));
        assertTrue(MatterPortGate.itemSlotOpen(1, false));
        assertTrue(MatterPortGate.aeExtractOpen(1, true, false));
        assertFalse(MatterPortGate.aeExtractOpen(1, false, true));
        assertTrue(MatterPortGate.fluidChannelOpen(1, true, false));
        assertFalse(MatterPortGate.fluidChannelOpen(1, false, true));
        assertTrue(MatterPortGate.chemicalChannelOpen(1, true, false));
        assertFalse(MatterPortGate.chemicalChannelOpen(1, false, true));
        assertTrue(MatterPortGate.nuclearWasteOpen(1, true, true, false));
        assertFalse(MatterPortGate.nuclearWasteOpen(1, true, false, false));
    }

    @Test
    @DisplayName("时代Ⅱ起：没端口则全部通道关闭（含 AE 旧抽取）")
    void eraTwoRequiresPortForEveryChannel() {
        assertFalse(MatterPortGate.itemSlotOpen(2, false));
        assertFalse(MatterPortGate.aeExtractOpen(2, true, false));
        assertFalse(MatterPortGate.fluidChannelOpen(2, true, false));
        assertFalse(MatterPortGate.chemicalChannelOpen(2, true, false));
        assertTrue(MatterPortGate.itemSlotOpen(2, true));
        assertTrue(MatterPortGate.aeExtractOpen(2, true, true));
        assertTrue(MatterPortGate.fluidChannelOpen(2, true, true));
        assertTrue(MatterPortGate.chemicalChannelOpen(2, true, true));
    }

    @Test
    @DisplayName("时代Ⅱ起：三个新研究逐项缺失都只关对应通道")
    void eraTwoMissingResearchClosesItsChannel() {
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.ITEM, true, true, false, true));
        assertTrue(MatterPortGate.channelAccepts(MatterPortGate.Channel.FLUID, true, true, true, true));
        assertTrue(MatterPortGate.channelAccepts(MatterPortGate.Channel.CHEMICAL, true, true, true, true));
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.FLUID, true, true, false, true));
        assertTrue(MatterPortGate.channelAccepts(MatterPortGate.Channel.ITEM, true, true, true, true));
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.CHEMICAL, true, true, false, true));
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.CHEMICAL, true, true, true, false));
    }

    @Test
    @DisplayName("时代Ⅱ起：旧解锁缺失同样关闭对应通道")
    void eraTwoMissingOldUnlockClosesChannel() {
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.ITEM, true, false, true, true));
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.FLUID, true, false, true, true));
        assertFalse(MatterPortGate.channelAccepts(MatterPortGate.Channel.CHEMICAL, true, false, true, true));
        assertTrue(MatterPortGate.channelAccepts(MatterPortGate.Channel.ITEM, true, true, true, true));
    }

    @Test
    @DisplayName("时代Ⅱ起：放射性化学品要 nuclear_input，普通化学品不要")
    void eraTwoRadioactiveNeedsNuclearInput() {
        assertTrue(MatterPortGate.nuclearWasteOpen(2, true, true, true));
        assertFalse(MatterPortGate.nuclearWasteOpen(2, true, false, true));
        assertFalse(MatterPortGate.nuclearWasteOpen(2, true, true, false));
        assertTrue(MatterPortGate.channelAccepts(MatterPortGate.Channel.CHEMICAL, true, true, true, true));
    }

    @Test
    @DisplayName("时代Ⅱ起：AE 旧抽取与手动核心槽各自的门槛不同")
    void eraTwoAeExtractVsManualSlot() {
        assertTrue(MatterPortGate.itemSlotOpen(2, true));
        assertFalse(MatterPortGate.itemSlotOpen(2, false));
        assertTrue(MatterPortGate.aeExtractOpen(2, true, true));
        assertFalse(MatterPortGate.aeExtractOpen(2, true, false));
        assertFalse(MatterPortGate.aeExtractOpen(2, false, true));
    }

    @Test
    @DisplayName("时代Ⅰ 三件输入回退仍成立：旧解锁原样放行，未解锁原样拒绝")
    void eraOneThreeInputFallbackStillHolds() {
        assertTrue(MatterPortGate.itemSlotOpen(1, false));
        assertTrue(MatterPortGate.aeExtractOpen(1, true, false));
        assertFalse(MatterPortGate.aeExtractOpen(1, false, true));
        assertTrue(MatterPortGate.fluidChannelOpen(1, true, false));
        assertFalse(MatterPortGate.fluidChannelOpen(1, false, true));
        assertTrue(MatterPortGate.chemicalChannelOpen(1, true, false));
        assertFalse(MatterPortGate.chemicalChannelOpen(1, false, true));
        assertTrue(MatterPortGate.nuclearWasteOpen(1, true, true, false));
        assertFalse(MatterPortGate.nuclearWasteOpen(1, true, false, false));
        assertFalse(MatterPortGate.nuclearWasteOpen(1, false, true, true));
    }

    @Test
    @DisplayName("时代Ⅱ 三件输入任一门槛不满足就关闭")
    void eraTwoThreeInputsClosedWhenAnyRequirementMissing() {
        assertFalse(MatterPortGate.itemSlotOpen(2, false));
        assertFalse(MatterPortGate.aeExtractOpen(2, true, false));
        assertFalse(MatterPortGate.fluidChannelOpen(2, true, false));
        assertFalse(MatterPortGate.chemicalChannelOpen(2, true, false));
        assertFalse(MatterPortGate.nuclearWasteOpen(2, true, true, false));
        assertTrue(MatterPortGate.itemSlotOpen(2, true));
        assertTrue(MatterPortGate.aeExtractOpen(2, true, true));
        assertTrue(MatterPortGate.fluidChannelOpen(2, true, true));
        assertTrue(MatterPortGate.chemicalChannelOpen(2, true, true));
    }

    @Test
    @DisplayName("时代状态不可判定（快照缺失）时所有端口门槛关闭，不得回落时代Ⅰ")
    void unknownEraStateClosesEveryInputGate() {
        int unknown = MatterPortGate.UNKNOWN_ERA_RANK;
        assertFalse(MatterPortGate.eraStateKnown(unknown));
        assertTrue(MatterPortGate.eraStateKnown(1));
        assertTrue(MatterPortGate.eraStateKnown(2));
        assertFalse(MatterPortGate.itemSlotOpen(unknown, true));
        assertFalse(MatterPortGate.aeExtractOpen(unknown, true, true));
        assertFalse(MatterPortGate.fluidChannelOpen(unknown, true, true));
        assertFalse(MatterPortGate.chemicalChannelOpen(unknown, true, true));
        assertFalse(MatterPortGate.nuclearWasteOpen(unknown, true, true, true));
    }

    @Test
    @DisplayName("无 Mekanism 能力：化学品研究逻辑关闭，其他端口节点不受影响")
    void researchWithoutMekanismAbilityClosed() {
        assertFalse(MatterPortGate.researchAllowed(MatterPortGate.NODE_CHEMICAL, true, false));
        assertTrue(MatterPortGate.researchAllowed(MatterPortGate.NODE_ITEM, true, false));
        assertTrue(MatterPortGate.researchAllowed(MatterPortGate.NODE_FLUID, true, false));
    }

    @Test
    @DisplayName("无自动研究能力位时，自动研究逻辑关闭")
    void autoResearchAbilityGateClosedWithoutUpgrade() {
        assertFalse(dev.voidcore.upgrade.queue.AutoResearch.isUnlocked(0));
        assertFalse(dev.voidcore.upgrade.queue.AutoResearch.isUnlocked(-1));
        assertTrue(dev.voidcore.upgrade.queue.AutoResearch.isUnlocked(1));
    }

    @Test
    @DisplayName("插入、能力、容量与吞噬四条路径都接到时代门槛")
    void eraGateIsWiredIntoAllPaths() throws IOException {
        Path java = Path.of("src", "main", "java", "dev", "voidcore");
        String core = Files.readString(java.resolve("blockentity/PowerCoreBlockEntity.java"));
        String fluid = Files.readString(java.resolve("blockentity/FluidInputHandler.java"));
        String chemical = Files.readString(java.resolve("compat/mekanism/MekanismChemicalHandler.java"));
        String caps = Files.readString(java.resolve("registry/ModCapabilities.java"));
        String registrar = Files.readString(java.resolve("compat/mekanism/MekanismCapabilityRegistrar.java"));
        assertTrue(core.contains("matterItemInputOpen()"));
        assertTrue(core.contains("matterFluidInputOpen()"));
        assertTrue(core.contains("matterChemicalInputOpen()"));
        assertTrue(core.contains("matterNuclearWasteInputOpen()"));
        assertTrue(core.contains("matterAeExtractOpen()"));
        assertTrue(caps.contains("be.matterItemInputOpen()"));
        assertTrue(caps.contains("be.matterFluidInputOpen()"));
        assertTrue(registrar.contains("be.matterChemicalInputOpen()"));

        String coreCode = withoutComments(core);
        String fluidCode = withoutComments(fluid);
        String chemicalCode = withoutComments(chemical);

        // 流体：入口 isFluidValid / fill / consumeInternal 都先问统一门槛 matterFluidStackAllowed，
        // 再由它委托 core 的时代门 matterFluidInputOpen(eraRank) -> MatterPortGate.fluidChannelOpen。
        String fluidValid = normalized(methodBody(fluidCode,
                "public boolean isFluidValid(int tank, FluidStack stack)"));
        assertTrue(fluidValid.contains("if (!this.core.matterFluidStackAllowed(fluidId)) { return false; }"),
                "流体入口 isFluidValid 必须把统一门槛作为拒绝分支：不通过直接 return false");
        int fluidGateAt = fluidValid.indexOf("this.core.matterFluidStackAllowed(fluidId)");
        int fluidAcceptAt = fluidValid.indexOf("return this.tank.isEmpty()");
        assertTrue(fluidGateAt >= 0 && fluidAcceptAt > fluidGateAt,
                "流体 isFluidValid 必须先检查 matterFluidStackAllowed 再进入槽内容兼容判定");

        String fluidFill = normalized(methodBody(fluidCode,
                "public int fill(FluidStack resource, FluidAction action)"));
        assertTrue(fluidFill.contains("if (resource == null || resource.isEmpty() || !isFluidValid(TANK, resource)) { return 0; }"),
                "流体 fill 必须在入口拒绝分支里调用 isFluidValid(TANK, resource)");
        int fillCheckAt = fluidFill.indexOf("!isFluidValid(TANK, resource)");
        int fillWriteAt = fluidFill.indexOf("this.tank = ");
        assertTrue(fillCheckAt >= 0 && fillWriteAt > fillCheckAt,
                "流体 fill 必须先经过 isFluidValid 再写入槽（拒绝分支位于写槽之前）");

        String fluidConsume = normalized(methodBody(fluidCode, "int consumeInternal(int mb)"));
        assertTrue(fluidConsume.contains("if (this.tank.isEmpty() || !this.core.matterFluidStackAllowed("),
                "流体 consumeInternal 必须在扣减槽前调用 matterFluidStackAllowed");
        int consumeGateAt = fluidConsume.indexOf("!this.core.matterFluidStackAllowed(");
        int consumeRejectAt = fluidConsume.indexOf("return 0;", consumeGateAt);
        int consumeWriteAt = fluidConsume.indexOf("this.tank = ");
        assertTrue(consumeGateAt >= 0 && consumeRejectAt > consumeGateAt && consumeWriteAt > consumeRejectAt,
                "流体 consumeInternal 必须先检查统一门槛并拒绝返回 0，之后才扣减/改写槽");

        String fluidAllowed = normalized(methodBody(coreCode,
                "public boolean matterFluidStackAllowed(ResourceLocation id)"));
        assertTrue(fluidAllowed.contains("matterFluidInputOpen(eraRank)"),
                "matterFluidStackAllowed 必须实际委托时代门 matterFluidInputOpen");
        assertTrue(normalized(methodBody(coreCode, "private boolean matterFluidInputOpen(int eraRank)"))
                        .contains("MatterPortGate.fluidChannelOpen(eraRank"),
                "matterFluidInputOpen 必须把时代判定委托给 MatterPortGate.fluidChannelOpen");

        assertTrue(chemical.contains("matterChemicalInputOpen()"));

        // 化学品：能力过滤 isValid、插入 insertChemical、消化 consumeInternal、直接写槽 setter
        // 都必须经过统一门槛 matterChemicalStackAllowed；放射性栈再附加核废料门。
        String chemicalValid = normalized(methodBody(chemicalCode,
                "public boolean isValid(int tank, ChemicalStack stack)"));
        assertTrue(chemicalValid.contains(
                        "if (!this.core.matterChemicalStackAllowed(chemicalId(stack), stack.isRadioactive())) { return false; }"),
                "化学品 isValid 必须在拒绝分支把化学品 id 与 isRadioactive 结果交给统一门槛 matterChemicalStackAllowed");
        int validGateAt = chemicalValid.indexOf(
                "this.core.matterChemicalStackAllowed(chemicalId(stack), stack.isRadioactive())");
        int validAcceptAt = chemicalValid.indexOf("if (this.tank.isEmpty())");
        assertTrue(validGateAt >= 0 && validAcceptAt > validGateAt,
                "化学品 isValid 必须先检查统一门槛再进入槽内容兼容判定");

        String chemicalInsert = normalized(methodBody(chemicalCode,
                "public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action)"));
        assertTrue(chemicalInsert.contains(
                        "if (tank != TANK || stack == null || stack.isEmpty() || !isValid(TANK, stack)) { "
                                + "return stack == null ? ChemicalStack.EMPTY : stack; }"),
                "化学品 insertChemical 必须在入口拒绝分支里调用 isValid(TANK, stack)");
        int insertCheckAt = chemicalInsert.indexOf("!isValid(TANK, stack)");
        int insertWriteAt = chemicalInsert.indexOf("this.tank = ");
        assertTrue(insertCheckAt >= 0 && insertWriteAt > insertCheckAt,
                "化学品 insertChemical 必须先在入口经过 isValid 再写入槽（SIMULATE 不写、execute 才写）");

        String chemicalConsume = normalized(methodBody(chemicalCode, "public long consumeInternal(long units)"));
        assertTrue(chemicalConsume.contains(
                        "if (!this.core.matterChemicalStackAllowed(chemicalId(this.tank), radioactive())) { return 0L; }"),
                "化学品 consumeInternal 必须在扣减槽前经过统一门槛");
        int chemicalConsumeGateAt = chemicalConsume.indexOf(
                "this.core.matterChemicalStackAllowed(chemicalId(this.tank), radioactive())");
        int chemicalConsumeRejectAt = chemicalConsume.indexOf("return 0L;", chemicalConsumeGateAt);
        int chemicalConsumeWriteAt = chemicalConsume.indexOf("this.tank = ");
        assertTrue(chemicalConsumeGateAt >= 0 && chemicalConsumeRejectAt > chemicalConsumeGateAt
                        && chemicalConsumeWriteAt > chemicalConsumeRejectAt,
                "化学品 consumeInternal 必须先检查统一门槛并拒绝返回 0L，之后才扣减/改写槽");

        String chemicalAllowed = normalized(methodBody(coreCode,
                "public boolean matterChemicalStackAllowed(ResourceLocation id, boolean radioactive)"));
        assertTrue(chemicalAllowed.contains("matterChemicalInputOpen(eraRank)"),
                "matterChemicalStackAllowed 必须实际委托化学品通道时代门");
        assertTrue(chemicalAllowed.contains("!radioactive || matterNuclearWasteInputOpen(eraRank)"),
                "统一委托门必须对放射性栈执行 matterNuclearWasteInputOpen");
        assertTrue(normalized(methodBody(coreCode, "private boolean matterChemicalInputOpen(int eraRank)"))
                        .contains("MatterPortGate.chemicalChannelOpen(eraRank"),
                "matterChemicalInputOpen 必须把时代判定委托给 MatterPortGate.chemicalChannelOpen");
        assertTrue(normalized(methodBody(coreCode, "private boolean matterNuclearWasteInputOpen(int eraRank)"))
                        .contains("MatterPortGate.nuclearWasteOpen(eraRank"),
                "matterNuclearWasteInputOpen 必须把时代与核废料判定委托给 MatterPortGate.nuclearWasteOpen");
    }

    @Test
    @DisplayName("端口物品在 isItemValid / feed / consumeFromInputSlot 三处都被早期拒绝")
    void matterPortItemIsNeverFuel() throws IOException {
        String core = readCore();
        int inputHandlerAt = core.indexOf("this.inputHandler = new ItemStackHandler(1)");
        assertTrue(inputHandlerAt >= 0, "找不到 this.inputHandler 的 ItemStackHandler");
        String inputHandler = core.substring(inputHandlerAt,
                Math.min(core.length(), inputHandlerAt + 3000));
        assertTrue(inputHandler.contains("MATTER_CONVERSION_PORT"));
        assertTrue(inputHandler.contains("VOID_COMPAT_CARD"));
        assertTrue(window(core, "public boolean feed(ItemStack stack, @Nullable Player player)", 1600)
                .contains("MATTER_CONVERSION_PORT"));
        assertTrue(window(core, "private int consumeFromInputSlot(int budget, int eraRank)", 900)
                .contains("MATTER_CONVERSION_PORT"));
        // 原有的 void_core pending 与兼容卡语义保留
        assertTrue(window(core, "private int consumeFromInputSlot(int budget, int eraRank)", 3000)
                .contains("VOID_CORE"));
        // 原 AE 排除仍保留
        assertTrue(window(core, "private int extractFromAe(int remainingBudget, int eraRank)", 3000)
                .contains("matterPortKey"));
    }

    @Test
    @DisplayName("setChemicalInTank 对放射性化学品也走 matterNuclearWasteInputOpen")
    void setChemicalInTankChecksNuclearGate() throws IOException {
        String chemical = Files.readString(Path.of("src", "main", "java", "dev", "voidcore",
                "compat", "mekanism", "MekanismChemicalHandler.java"));
        String body = normalized(methodBody(withoutComments(chemical),
                "public void setChemicalInTank(int tank, ChemicalStack stack)"));
        assertTrue(body.contains("isRadioactive()"));

        // 通道门必须先于任何清空/写入分支：快照缺失或未过化学品通道时，连清空都不许改槽。
        String channelGate = "if (!this.core.matterChemicalInputOpen()) { return; }";
        int channelGateAt = body.indexOf(channelGate);
        int clearBranchAt = body.indexOf("if (stack == null || stack.isEmpty())");
        int clearWriteAt = body.indexOf("this.tank = ChemicalStack.EMPTY;", Math.max(0, clearBranchAt));
        assertTrue(channelGateAt >= 0 && clearBranchAt > channelGateAt && clearWriteAt > clearBranchAt,
                "setChemicalInTank 的化学品通道门必须在清空分支与清空写槽之前");

        // 非空栈：把实际化学品 id 与 isRadioactive() 交给统一门槛；放射性栈再由统一门槛附加核废料门。
        String stackGate = "if (!this.core.matterChemicalStackAllowed(chemicalId(stack), stack.isRadioactive())) { return; }";
        int stackGateAt = body.indexOf(stackGate);
        int capAt = body.indexOf("long cap = capacityUnits();");
        int writeAt = body.indexOf("this.tank = ", Math.max(0, stackGateAt));
        assertTrue(stackGateAt >= 0,
                "setter 必须把化学品 id 与 isRadioactive 结果交给统一门槛，不能绕开核废料闸");
        assertTrue(capAt > stackGateAt && writeAt > stackGateAt,
                "统一门槛拒绝分支必须位于容量夹取与非空写槽之前");

        String core = withoutComments(readCore());
        String chemicalAllowed = normalized(methodBody(core,
                "public boolean matterChemicalStackAllowed(ResourceLocation id, boolean radioactive)"));
        assertTrue(chemicalAllowed.contains("matterChemicalInputOpen(eraRank)"));
        assertTrue(chemicalAllowed.contains("!radioactive || matterNuclearWasteInputOpen(eraRank)"),
                "统一委托门必须对放射性栈执行 matterNuclearWasteInputOpen");
        assertTrue(normalized(methodBody(core, "private boolean matterNuclearWasteInputOpen(int eraRank)"))
                        .contains("MatterPortGate.nuclearWasteOpen(eraRank"),
                "matterNuclearWasteInputOpen 必须把核废料判定委托给 MatterPortGate.nuclearWasteOpen");
    }

    @Test
    @DisplayName("五个输入门与两类研究入口都接 snapshot-available guard；自动研究先短路普通节点")
    void snapshotGuardAndResearchShortCircuitWired() throws IOException {
        String core = readCore();
        for (String signature : new String[] {
                "public boolean matterItemInputOpen()",
                "public boolean matterFluidInputOpen()",
                "public boolean matterChemicalInputOpen()",
                "public boolean matterNuclearWasteInputOpen()",
                "public boolean matterAeExtractOpen()"}) {
            assertTrue(window(core, signature, 200).contains("matterEraRank()"),
                    signature + " 必须走 snapshot 可见的时代判定");
        }
        String era = window(core, "private int matterEraRank()", 400);
        assertTrue(era.contains("ServerUpgradeAccess.isAvailable()"));
        assertTrue(era.contains("UNKNOWN_ERA_RANK"));

        String research = window(core, "public boolean matterPortResearchAllowed(String nodeId)", 1400);
        int shortCircuit = research.indexOf("isResearchNode(nodeId)");
        int call = research.indexOf("MatterPortGate.researchAllowed(");
        int worldQuery = research.indexOf("hasMatterPort()", Math.max(0, call));
        assertTrue(shortCircuit >= 0 && shortCircuit < worldQuery,
                "matterPortResearchAllowed 必须先 isResearchNode 短路，普通节点不扫世界");
        assertTrue(research.contains("ServerUpgradeAccess.isAvailable()"));
        int eraOneShort = research.indexOf("eraEnforcesPort(currentEraRank())");
        assertTrue(eraOneShort >= 0 && eraOneShort < worldQuery,
                "时代Ⅰ不应因端口检查触发 hasMatterPort() 世界查询");

        String auto = window(core, "private void tickAutoResearch()", 12000);
        assertTrue(auto.contains("ServerUpgradeAccess.isAvailable()"));
        int isResearch = auto.indexOf("MatterPortGate.isResearchNode(nodeId)");
        int allowed = auto.indexOf("matterPortResearchAllowed(nodeId)", Math.max(0, isResearch));
        assertTrue(isResearch >= 0 && allowed > isResearch,
                "tickAutoResearch 必须先 isResearchNode 短路再问端口门槛");
    }

    private static String readCore() throws IOException {
        return Files.readString(Path.of("src", "main", "java", "dev", "voidcore",
                "blockentity", "PowerCoreBlockEntity.java"));
    }

    private static String window(String source, String signature, int length) {
        int at = source.indexOf(signature);
        assertTrue(at >= 0, "找不到源码签名：" + signature);
        return source.substring(at, Math.min(source.length(), at + length));
    }

    /** 去掉源码注释（保留字符串与字符字面量），避免注释中的字面量造成假通过。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                i += 2;
                while (i < source.length() && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i < source.length()
                        && !(source.charAt(i) == '*' && i + 1 < source.length()
                        && source.charAt(i + 1) == '/')) {
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i = Math.min(source.length(), i + 2);
            } else if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < source.length()) {
                    char d = source.charAt(i);
                    out.append(d);
                    i++;
                    if (d == '\\' && i < source.length()) {
                        out.append(source.charAt(i));
                        i++;
                    } else if (d == quote) {
                        break;
                    }
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 按花括号配平截取真实方法体（不含两端花括号），避免固定字符窗口漏检。 */
    private static String methodBody(String code, String signature) {
        int at = code.indexOf(signature);
        assertTrue(at >= 0, "找不到方法定义：" + signature);
        int open = code.indexOf('{', at + signature.length());
        assertTrue(open >= 0, "方法缺少方法体：" + signature);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                for (i++; i < code.length(); i++) {
                    char d = code.charAt(i);
                    if (d == '\\') {
                        i++;
                    } else if (d == quote) {
                        break;
                    }
                }
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return code.substring(open + 1, i);
            }
        }
        throw new AssertionError("方法体大括号未闭合：" + signature);
    }

    /** 折叠空白，便于对多行调用做拒绝分支与先后顺序断言。 */
    private static String normalized(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }
}
