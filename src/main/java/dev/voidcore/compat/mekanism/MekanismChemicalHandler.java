package dev.voidcore.compat.mekanism;

import dev.voidcore.blockentity.ChemicalInputPort;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.resources.ResourceLocation;

/**
 * 发电核心的**化学品输入槽**（M2-001-C2 / SIDE_CONFIG_DESIGN §2.4 第 3 层 / AD-7）。
 *
 * <p><b>这是全项目唯一 import {@code mekanism.*} 的实现类</b>（连同同包的
 * {@link MekanismCapabilityRegistrar}），并且只在装了 Mekanism 时才会被 JVM 加载：</p>
 * <ul>
 *   <li>入口链：{@code ModCapabilities} → {@link MekanismCompat#registerChemical}（零 Mekanism 类型）
 *       → {@code isAvailable()} 为真 → {@link MekanismCapabilityRegistrar} → 本类；</li>
 *   <li>没装 Mekanism 时 {@code isAvailable()} 在触碰本类之前就返回，本类的字节码永不被解析。</li>
 * </ul>
 *
 * <p><b>签名来源</b>（javap 实测 Mekanism 1.21.1-10.7.19.85，非文档推测）：
 * {@code getChemicalTanks()}/{@code getChemicalInTank(int)}/{@code setChemicalInTank(int, ChemicalStack)}/
 * {@code getChemicalTankCapacity(int)}/{@code isValid(int, ChemicalStack)}/
 * {@code insertChemical(int, ChemicalStack, Action)}（返回<b>余量</b>）/
 * {@code extractChemical(int, long, Action)}（返回<b>抽出量</b>）。</p>
 *
 * <p><b>只进不出</b>：{@code extractChemical} 恒返回 {@link ChemicalStack#EMPTY}。
 * 与物品的 {@code inputView.extractItem}、流体的 {@code drain} 同一纪律 —— 否则管道能把刚灌进去的
 * 化学品抽回来，配合「喂养涨联系度」就是无限刷联系度。真正的消化走
 * {@link #consumeInternal(long)}，那是 {@link ChemicalInputPort} 的方法，不对管道暴露。</p>
 *
 * <p><b>容量与换算</b>：容量 = 吞吐上限（个/tick）× {@link ChemicalInputPort#UNITS_PER_ITEM}，
 * 每 tick 只吞整数个当量，余量留到下一 tick 凑整（与流体槽完全同构）。</p>
 *
 * <p><b>两级输入闸门（M2-001-C2 第 4 层，用户裁决）</b>：</p>
 * <ol>
 *   <li><b>能力注册层</b>：未点 {@code chemical_input} 时本 provider 根本不注册，化学品连门都没有
 *       （见 {@link MekanismCapabilityRegistrar}）。这是最彻底的一档 —— 管道压根查不到能力。</li>
 *   <li><b>栈内容层</b>：点了 {@code chemical_input} 之后，普通化学品能进，但<b>放射性化学品
 *       （核废料）</b>还要再过 {@code nuclear_input} 这道闸。这一档<b>不能</b>用「不注册能力」表达
 *       （会连普通化学品一起挡掉），所以落在 {@link #isValid(int, ChemicalStack)} 里。</li>
 * </ol>
 *
 * <p>也就是说：{@code chemical_input} 解锁能力，{@code nuclear_input} 解锁辐射品的<b>可接受性</b>；
 * 未点 {@code nuclear_input} 时管道对辐射品得到 {@code isValid == false}，连模拟插入都不会发生
 * （不是先灌进去再退回）。</p>
 */
public final class MekanismChemicalHandler implements IChemicalHandler, ChemicalInputPort {

    /** 唯一一个槽。 */
    private static final int TANK = 0;

    private final PowerCoreBlockEntity core;

    /** 当前内容；空槽用 {@link ChemicalStack#EMPTY}。每次变更都换成新实例，绝不原地改共享栈。 */
    private ChemicalStack tank = ChemicalStack.EMPTY;

    public MekanismChemicalHandler(PowerCoreBlockEntity core) {
        this.core = core;
    }

    // ---- 中立端口（主代码只认这几个）------------------------------------------------------

    @Override
    public long amountUnits() {
        return this.tank.isEmpty() ? 0L : this.tank.getAmount();
    }

    @Override
    public long capacityUnits() {
        return this.core.chemicalCapacityUnits();
    }

    @Override
    public ResourceLocation chemicalId() {
        return chemicalId(this.tank);
    }

    @Override
    public boolean radioactive() {
        return !this.tank.isEmpty() && this.tank.isRadioactive();
    }

    private static ResourceLocation chemicalId(ChemicalStack stack) {
        return stack == null || stack.isEmpty()
                ? null : MekanismAPI.CHEMICAL_REGISTRY.getKey(stack.getChemical());
    }

    /**
     * 内部消化：扣掉 {@code units} 并返回真正扣掉的量。
     *
     * <p>不走 {@code extractChemical}，因为对外的抽取必须恒空（见类注释）。</p>
     */
    @Override
    public long consumeInternal(long units) {
        if (!this.core.matterChemicalStackAllowed(chemicalId(this.tank), radioactive())) {
            return 0L;
        }
        long stored = amountUnits();
        if (units <= 0L || stored <= 0L) {
            return 0L;
        }
        long taken = Math.min(units, stored);
        long left = stored - taken;
        if (left <= 0L) {
            this.tank = ChemicalStack.EMPTY;
        } else {
            ChemicalStack next = this.tank.copy();
            next.setAmount(left);
            this.tank = next;
        }
        this.core.setChanged();
        return taken;
    }

    // ---- IChemicalHandler ----------------------------------------------------------------

    @Override
    public int getChemicalTanks() {
        return 1;
    }

    @Override
    public ChemicalStack getChemicalInTank(int tank) {
        return tank == TANK ? this.tank : ChemicalStack.EMPTY;
    }

    /**
     * 直接写入槽内容（IChemicalHandler 的可写接口）。
     *
     * <p>会按容量夹取：某些模组用它做「回写未用掉的量」，不夹的话槽可能被写成超过容量。</p>
     */
    @Override
    public void setChemicalInTank(int tank, ChemicalStack stack) {
        if (tank != TANK) {
            return;
        }
        if (!this.core.matterChemicalInputOpen()) {
            return;
        }
        if (stack == null || stack.isEmpty()) {
            this.tank = ChemicalStack.EMPTY;
            this.core.setChanged();
            return;
        }
        // 直接写槽也要经过物态白名单和放射性门槛，不能绕过 isValid/insert/consume。
        if (!this.core.matterChemicalStackAllowed(chemicalId(stack), stack.isRadioactive())) {
            return;
        }
        long cap = capacityUnits();
        long amount = Math.min(Math.max(0L, stack.getAmount()), cap);
        if (amount <= 0L) {
            this.tank = ChemicalStack.EMPTY;
        } else {
            ChemicalStack next = stack.copy();
            next.setAmount(amount);
            this.tank = next;
        }
        this.core.setChanged();
    }

    @Override
    public long getChemicalTankCapacity(int tank) {
        return tank == TANK ? capacityUnits() : 0L;
    }

    /**
     * 收不收这一栈：先判<b>槽语义</b>，再判<b>核废料闸门</b>。
     *
     * <p><b>闸门为什么在这里而不是 {@link #insertChemical}</b>：{@code isValid} 是能力契约里给
     * 自动化预检用的那一半（Mekanism 的管道/机器插入前先问它），把过滤放在这里管道不会白跑一趟；
     * {@code insertChemical} 只管收。这是 Item/Fluid/Chemical 三个能力族的通用语义。</p>
     *
     * <p><b>为什么辐射品不能靠「不注册能力」实现</b>：{@code chemical_input} 一旦点开，
     * 普通化学品就要能进；辐射品是<b>同一个能力</b>里的更严一档，只能在这里按栈的内容拦。
     * 判断用 {@link ChemicalStack#isRadioactive()}（内部走 {@code Chemical#isRadioactive()}），
     * <b>不要</b>用 {@code ChemicalAttributes.Radiation} —— 后者自 Mekanism 10.7.11 起已
     * {@code @Deprecated(forRemoval = true)}，本地就是 10.7.19.85。</p>
     *
     * <p>未点 {@code nuclear_input} 时辐射品被拒（返回 {@code false} = 不合法），
     * 两个节点都点过则照常放行；普通化学品不受此闸门影响。</p>
     */
    @Override
    public boolean isValid(int tank, ChemicalStack stack) {
        if (tank != TANK || stack == null || stack.isEmpty()) {
            return false;
        }
        if (!this.core.matterChemicalStackAllowed(chemicalId(stack), stack.isRadioactive())) {
            return false;
        }
        if (this.tank.isEmpty()) {
            return true;
        }
        return ChemicalStack.isSameChemical(this.tank, stack);
    }

    /**
     * 接收推送：返回**装不下的余量**（Mekanism 的约定与 NeoForge 的 fill 不同，别照抄）。
     *
     * <p>{@code SIMULATE} 分支只算不写 —— 管道普遍先模拟探容量再执行真灌。</p>
     */
    @Override
    public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
        if (tank != TANK || stack == null || stack.isEmpty() || !isValid(TANK, stack)) {
            return stack == null ? ChemicalStack.EMPTY : stack;
        }
        long stored = amountUnits();
        long free = capacityUnits() - stored;
        if (free <= 0L) {
            return stack;
        }
        long accepted = Math.min(free, stack.getAmount());
        if (accepted <= 0L) {
            return stack;
        }
        if (action != null && action.execute()) {
            ChemicalStack next = stack.copy();
            next.setAmount(stored + accepted);
            this.tank = next;
            this.core.setChanged();
        }
        long leftover = stack.getAmount() - accepted;
        if (leftover <= 0L) {
            return ChemicalStack.EMPTY;
        }
        return stack.copyWithAmount(leftover);
    }

    /** 恒空：外部抽不出任何化学品（只进不出，见类注释）。 */
    @Override
    public ChemicalStack extractChemical(int tank, long amount, Action action) {
        return ChemicalStack.EMPTY;
    }
}
