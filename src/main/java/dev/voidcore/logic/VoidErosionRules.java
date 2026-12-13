package dev.voidcore.logic;

/**
 * 虚空侵蚀领域的<b>消费与碰撞规则</b>（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>维持费用（用户明确口径，不折算、不加配置）</h2>
 *
 * <p><b>每 tick 消耗 1 颗虚空结晶</b>（{@code voidcore:void_core}），覆盖
 * {@code EXPANDING} 与 {@code MAINTAINING} 的<b>每一个服务器 tick</b>。
 * 这里刻意<b>没有</b>「每 N tick 一颗」「每秒一颗」之类的倍率或间隔常量 ——
 * 用户口径就是 1 tick 1 颗，任何 interval 字段都会让实现偏离这个口径。</p>
 *
 * <p>创造模式免耗遵循 {@code VoidWandItem} 的既有惯例：创造玩家不扣物品，但
 * 「这一 tick 已付费」的判定照走，所以创造模式下领域不会因为缺晶自动收回。</p>
 *
 * <h2>为什么付费逻辑要能被单测</h2>
 *
 * <p>「每 tick 恰好一颗」是这套玩法唯一的成本边界，写错一格（0.5 秒一颗、或同一 tick 扣两次）
 * 只有靠玩家算账才会发现。所以把「找结晶 / 扣一颗 / 创造免耗」压成
 * {@link #pay(Purse)}，让 JUnit 直接钉死：空包付不出、一包只扣一颗、创造不扣。</p>
 */
public final class VoidErosionRules {
    public static final float FIELD_DAMAGE = 4.0F;

    public enum WandAction { RESTORE_FIELD, RESTORE_EXISTING, RELEASE_SURFACE }

    public static WandAction wandAction(boolean owned, boolean voidBlock) {
        if (!voidBlock) return WandAction.RELEASE_SURFACE;
        return owned ? WandAction.RESTORE_FIELD : WandAction.RESTORE_EXISTING;
    }

    public static boolean blocksExit(boolean active, boolean immune, boolean inside, boolean destinationInside) {
        return active && !immune && inside && !destinationInside;
    }

    public static boolean recoverable(boolean fieldSnapshot, boolean stillStandable, boolean owned) {
        return fieldSnapshot && stillStandable && !owned;
    }

    /** 每 tick 消耗的虚空结晶数量。<b>口径固定为 1，不提供配置项。</b> */
    public static final int CRYSTALS_PER_TICK = 1;

    // =====================================================================
    // 半径推导（侵蚀模块可堆叠，用户已裁决：基础 16，每多 1 个 +4，上限 4 个）
    //
    // ★ 这里刻意**不另存字面量**，而是引用 VoidSphereGeometry 的常量：
    //   同一个概念（基础半径 / 每级增量 / 档位上限）只能有一个真相。
    //   本项目已有纪律先例（见 VoidWorkbenchAdapter 类注释「两张表迟早会漂移」）。
    //   如果反过来让几何类引用规则类，会在「几何是纯数值、规则是玩法口径」之间
    //   造成反向依赖，所以统一把数值放在几何类、玩法口径在这里转发。
    // =====================================================================

    /**
     * 只装 1 个侵蚀模块时的<b>有效半径</b>。
     *
     * <p>「有效」= 玩家实际感受到的球半径（裁掉凸起层之后）。
     * 参数半径由 {@link #parameterRadius(int)} 给出（比有效半径大 1）。</p>
     */
    public static final int BASE_RADIUS = VoidSphereGeometry.BASE_EFFECTIVE_RADIUS;

    /** 每多装 1 个侵蚀模块，有效半径增加多少格。 */
    public static final int RADIUS_PER_EXTRA_MODULE = VoidSphereGeometry.RADIUS_PER_LEVEL;

    /** 侵蚀模块最多能装几个（第 5 个装不进去，与手杖插件的 maxCount 同构）。 */
    public static final int MAX_MODULES = VoidSphereGeometry.MAX_LEVEL;

    /**
     * 有效半径：{@code 16 + 4 × (count − 1)}，{@code count} 夹到 {@code [1, 4]}。
     *
     * <p>半径与几何的对应关系由 {@link VoidSphereGeometry#ofLevel(int)} 负责，
     * 本方法只是「玩法口径 → 数值」的转发。两者必须一致，测试会交叉断言。</p>
     *
     * @param moduleCount 头盔上装的侵蚀模块颗数
     * @return 16 / 20 / 24 / 28；{@code count <= 0} 时返回 0（模块未生效，调用方应先拒）
     */
    public static int effectiveRadius(int moduleCount) {
        if (moduleCount <= 0) {
            return 0;
        }
        int clamped = Math.min(moduleCount, MAX_MODULES);
        return BASE_RADIUS + RADIUS_PER_EXTRA_MODULE * (clamped - 1);
    }

    /**
     * 参数半径 = 有效半径 + 1。
     *
     * <p>多出来的那 1 格是给「顶点凸起层」预留的：整数格球体的最外一层永远只有
     * 零星几格（半径 8 时是 6 个轴向顶点），必须丢掉，丢掉后有效半径就少 1，
     * 所以枚举几何时要用大一格的半径。详见 {@link VoidSphereGeometry}。</p>
     */
    public static int parameterRadius(int effectiveRadius) {
        return effectiveRadius + 1;
    }

    /**
     * 结晶钱包的最小抽象：只暴露「槽位数 / 这槽是不是结晶 / 这槽扣一颗 / 是否创造」。
     *
     * <p>Minecraft 侧由玩家背包实现；测试侧用一个几个 {@code int} 的假钱包实现。
     * 这样「怎么算结晶」与「创造是否免耗」只有一处真相（{@code VoidWandItem} 同款判定），
     * 不必在测试里模拟整个 {@code Inventory}。</p>
     */
    public interface Purse {

        /** 创造模式：不扣物品。 */
        boolean creative();

        /** 槽位总数。 */
        int slotCount();

        /** 该槽是否是虚空结晶。 */
        boolean isCrystal(int slot);

        /** 该槽的现存数量。 */
        int count(int slot);

        /** 从该槽扣掉 {@code amount} 颗。 */
        void consume(int slot, int amount);
    }

    private VoidErosionRules() {
    }

    /**
     * 扣一 tick 的维持费用。
     *
     * @return 是否付得起（{@code true} 表示这一 tick 可以继续维持）
     */
    public static boolean pay(Purse purse) {
        if (purse == null) {
            return false;
        }
        if (purse.creative()) {
            return true;
        }
        for (int slot = 0; slot < purse.slotCount(); slot++) {
            if (purse.isCrystal(slot) && purse.count(slot) > 0) {
                purse.consume(slot, CRYSTALS_PER_TICK);
                return true;
            }
        }
        return false;
    }

    /** 付不起时是否必须转入收回（把「缺晶」与「主动收回」收敛成同一条路径）。 */
    public static boolean mustRetractOnPaymentFailure() {
        return true;
    }

    public static boolean spheresOverlap(long dx, long dy, long dz, int radiusA, int radiusB) {
        long reach = (long) radiusA + radiusB;
        if (Math.abs(dx) > reach || Math.abs(dy) > reach || Math.abs(dz) > reach) return false;
        long distance = dx * dx + dy * dy + dz * dz;
        if (distance <= reach * reach) return true;
        if (distance >= (reach + 2) * (reach + 2)) return false;
        for (int offsetX = 0; offsetX <= Math.abs(dx); offsetX++) {
            for (int offsetY = 0; offsetY <= Math.abs(dy); offsetY++) {
                int remainingA = (radiusA + 1) * (radiusA + 1) - 1 - offsetX * offsetX - offsetY * offsetY;
                if (remainingA < 0) continue;
                int otherX = (int) Math.abs(dx) - offsetX;
                int otherY = (int) Math.abs(dy) - offsetY;
                int remainingB = (radiusB + 1) * (radiusB + 1) - 1 - otherX * otherX - otherY * otherY;
                if (remainingB >= 0 && (int) Math.sqrt(remainingA) + (int) Math.sqrt(remainingB) >= Math.abs(dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 处于该阶段的既有领域，是否仍然<b>占着</b>它的球、因而必须被新领域避开。
     *
     * <p><b>只有 {@code FINISHED} 才算不再占位。</b>特别地，{@code RETRACTING}
     * 也占位 —— 这一点看着反直觉（「它都在收回了，格子快还回去了」），
     * 但恰好相反：收回中的领域会继续把<b>它自己拥有的格</b>还原成原方块。
     * 如果新领域此刻在同一个球内展开，那些格会变成：</p>
     * <ol>
     *   <li>新领域扩张到这里时，格子还是虚空（旧领域尚未还原）→ 新领域
     *       {@code convert} 被「已是虚空就跳过」拦下，<b>不获得归属</b>；</li>
     *   <li>旧领域随后把这些格还原 → 新领域的球里出现一片<b>永久空洞</b>，
     *       而新领域既没有归属也不会去补（巡检只管自己拥有的格）。</li>
     * </ol>
     *
     * <p>所以「收回中就不算占位」是错的，会把两个领域的归属切成互不相交但空间重叠的
     * 两片，最终留下一洞。判据统一放在这里，避免服务端与测试各写一份。</p>
     */
    public static boolean reservesSpace(VoidErosionFieldState.Stage stage) {
        return stage != VoidErosionFieldState.Stage.FINISHED;
    }

    /**
     * 扩张期是否该跳过这一格。
     *
     * <p><b>已经是 {@code void_space} 的格必须跳过</b>：{@code VoidTerrain.convert}
     * 会把「当前状态」（也就是虚空块本身）写进 {@code VOID_TERRAIN} 快照，
     * 覆盖掉真正的原方块，那一格此后<b>永久不可还原</b>。这是整个特性里唯一
     * 会造成不可逆世界损坏的路径，所以判定放在最前面，且扩张与巡检共用。</p>
     *
     * @param alreadyVoidSpace 目标格当前是否已是虚空块
     * @param ownedByThisField 目标格是否已归本领域所有
     */
    public static boolean shouldSkipConvert(boolean alreadyVoidSpace, boolean ownedByThisField) {
        return alreadyVoidSpace || ownedByThisField;
    }

    /**
     * 收回期是否该跳过这一格。
     *
     * <p>只收回<b>自己转化的</b>格：手杖或其他领域造的虚空不属于本领域，
     * 擅自 {@code restore} 会把别人的地形还回去（甚至还原成别人的快照）。</p>
     */
    public static boolean shouldSkipRestore(boolean ownedByThisField) {
        return !ownedByThisField;
    }

    /**
     * 一次「还原尝试」的结论。
     *
     * <p>为什么需要一个枚举而不是 {@code boolean}：{@code VoidTerrain.restore} 只有
     * 一个 {@code boolean}，而调用方必须分清四件语义完全不同的事 ——
     * 不归自己（跳过）、已经没虚空可还（放弃归属）、还成功了、<b>本 tick 还不到还的时候</b>
     * （重试）。混成 boolean 就会出现「还失败就当收完」，也就是留洞。</p>
     */
    public enum RestoreDecision {
        /** 不是本领域转化的格：一律不碰。 */
        SKIP,
        /** 本领域的格，但当前已不是虚空块：没有可还原的东西，放弃归属。 */
        ABANDON,
        /** 本 tick 还原失败（多为实体占位 / 需支撑方块）：<b>留在队里下一 tick 重试</b>。 */
        RETRY,
        /** 还原成功。 */
        DONE
    }

    /**
     * 判定一次还原尝试该怎么记账。
     *
     * @param ownedByThisField 该格是否归本领域
     * @param stillVoidSpace   该格当前是否仍是虚空块
     * @param restored         {@code VoidTerrain.restore} 的返回值
     */
    public static RestoreDecision decideRestore(boolean ownedByThisField,
                                                boolean stillVoidSpace,
                                                boolean restored) {
        if (!ownedByThisField) {
            return RestoreDecision.SKIP;
        }
        if (!stillVoidSpace) {
            // 被别人改成别的方块了：本领域已无物可还，放弃归属即可，
            // 绝不能去覆盖对方（那会用它人的地形改写本领域快照）。
            return RestoreDecision.ABANDON;
        }
        return restored ? RestoreDecision.DONE : RestoreDecision.RETRY;
    }

    /**
     * 维持期巡检：这一格是否需要<b>补回虚空</b>。
     *
     * <p>只针对「本领域拥有、但已不是虚空」的格（被玩家填回、被爆炸替换、被水冲走）。
     * 补回必须走 {@code VoidTerrain.reinstateVoid}（只写方块、<b>不碰快照</b>），
     * <b>不能</b>走 {@link #shouldSkipConvert} 那条扩张期的判定 —— 后者对自己拥有的格
     * 一律跳过，借用它会让巡检变成纯空转。</p>
     *
     * @param ownedByThisField 该格是否归本领域
     * @param alreadyVoidSpace 该格当前是否仍是虚空块
     */
    public static boolean needsReinstate(boolean ownedByThisField, boolean alreadyVoidSpace) {
        return ownedByThisField && !alreadyVoidSpace;
    }

    /**
     * 收回期是否要<b>抑制虚空格的冻结与伤害</b>。
     *
     * <p><b>这是收回能成功的前提，不是优化。</b>{@code VoidSpaceBlock} 会把格内
     * <b>所有</b>实体速度清零（连创造/旁观与齐套者都冻结）。而
     * {@code VoidTerrain.restore} 在 {@code !level.isUnobstructed(original, pos, ...)}
     * 时拒绝还原 —— 也就是说：只要实体还站在要还原的那格里，还原<b>必然失败</b>；
     * 而它又因为被冻结而永远走不出去，于是那一格永久留在虚空状态。
     * 这是「收回」与「冻结」两条既有规格的直接冲突。</p>
     *
     * <p>解法：领域一旦进入收回，它<b>自己拥有的格</b>就不再冻结/伤害实体 ——
     * 占用者得以外移，随后重试还原即可成功。范围严格限定在
     * 「正在收回的领域 + 该领域拥有的格」，因此：</p>
     * <ul>
     *   <li>手杖造的虚空、尚未被本领域转化的格 → 冻结与伤害照旧；</li>
     *   <li>其他仍在维持的领域 → 冻结与伤害照旧；</li>
     *   <li>扩张/维持期的领域 → 冻结与伤害照旧（它此刻就是杀伤区）。</li>
     * </ul>
     *
     * <p>为什么按「本领域拥有的全部格」而不是只按「当前正在收回的那一层」：
     * 内层格里的实体同样是占位者，等轮到它的那一层时一样会挡住还原。
     * 从收回开始就整片放开，占用者才能抢在收缩壳层之前走出去 ——
     * 否则每层都要等实体自己「恰好」在这 2 tick 窗口里挪开。</p>
     *
     * <h2>为什么同一个维度是<b>必要条件</b>（不是优化）</h2>
     *
     * <p>方块坐标是<b>每维度独立</b>的：主世界与下界的 {@code (100, 64, 100)}
     * 是两个毫不相干的位置，而方块坐标本身<b>不含维度信息</b>。若只按坐标匹配，
     * 一个在下界收回中的领域就会把主世界同坐标的虚空格也解除冻结与伤害 ——
     * 那是另一名玩家正常使用的杀伤区，行为还取决于「另一个维度有没有人在收领域」，
     * 属于极难复现的跨维度串味。所以维度必须显式参与判定。</p>
     *
     * @param fieldRetracting 该领域是否正在收回
     * @param sameDimension   该领域与待判定坐标是否在同一维度
     * @param ownedByThisField 该格是否由该领域亲手转化
     */
    public static boolean suppressEffect(boolean fieldRetracting, boolean sameDimension,
                                         boolean ownedByThisField) {
        return fieldRetracting && sameDimension && ownedByThisField;
    }
}
