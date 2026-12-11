package dev.voidcore.block;

import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.world.VoidDamageSources;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空方格：手杖 / 侵蚀脉冲转化出来的空洞，<b>每 tick</b> 对非创造非旁观实体造成高额虚空伤害。
 *
 * <h2>伤害语义（2026-12 虚空侵蚀功能带来的变更）</h2>
 *
 * <p>规格：<b>VoidSpaceBlock 内全部非创造非旁观实体每 tick 固定承受高额虚空伤害并把速度清零</b>；
 * 玩家穿整套虚空装甲则<b>完全不受影响</b>（既不冻结也不受伤）。</p>
 *
 * <h2>为什么必须删掉原来的 UUID 冷却</h2>
 *
 * <p>旧实现用 {@code entity.getPersistentData()} 记一个时间戳，按 10 tick 去重
 * （半秒一次掉血）。那与「每 tick 固定伤害」直接冲突：只要保留任何按实体的冷却，
 * 高频伤害就会被自己拦住，玩家站在虚空里反而更安全。
 * 所以这里<b>彻底删除</b>了那条路径 —— 不是把间隔改成 1，而是连键一起删掉，
 * 避免以后有人「顺手调小一点」又变回有冷却的语义。
 * 高频连续伤害由「无冷却 + 专用伤害类型」共同保证，见下一节。</p>
 *
 * <h2>为什么每 tick 都能真的造成伤害</h2>
 *
 * <p>原版 {@code LivingEntity#hurt} 有一道无敌帧：{@code invulnerableTime > 10} 时走
 * 「只补差额」分支甚至直接返回 {@code false}（{@code LivingEntity:1162}），
 * 而每次成功受伤都会把 {@code invulnerableTime} 置 20
 * （{@code LivingEntity:1174} / {@code :1834}）。所以「每 tick 都造成伤害」
 * 在默认路径上<b>不可能</b>成立 —— 第二 tick 就被吃掉。</p>
 *
 * <p>解法用原版自己给持续伤害准备的那条路：伤害类型打
 * {@code minecraft:bypasses_cooldown} 标签。判定式是
 * {@code (float) invulnerableTime > 10.0F && !source.is(BYPASSES_COOLDOWN)}，
 * 命中标签就整段跳过无敌帧分支，每 tick 完整结算。
 * 这比自己扣血或清 {@code invulnerableTime} 干净得多 ——
 * 后者会顺带取消玩家刚吃到的其它伤害的无敌帧。
 * 伤害类型见 {@link VoidDamageSources#VOID_EROSION}。</p>
 *
 * <h2>免疫</h2>
 *
 * <p>三层，冻结范围逐层收窄：</p>
 * <ul>
 *   <li><b>穿齐整套虚空装甲的玩家：完全不生效</b>（{@link VoidArmorItem#isFullSet}，
 *       复用既有判定，不在本类重写「齐套」的定义）。领域对这类玩家没有任何影响 ——
 *       不冻结、不伤害。判定排在速度清零<b>之前</b>。</li>
 *   <li><b>创造模式与旁观者</b>：照常冻结，但免受伤害（规格原文「非创造非旁观」）。</li>
 *   <li><b>{@code isInvulnerableTo} 兜底</b>：和平模式、其它模组的无敌。照常冻结，不扣血。</li>
 * </ul>
 *
 * <h2>为什么还需要一个「每实体 gameTime 标记」</h2>
 *
 * <p>{@code entityInside} 是<b>按方块</b>调用的：原版 {@code Entity#checkInsideBlocks}
 * 会遍历实体 AABB 覆盖的每一格，各调用一次（{@code Entity:1019-1031}）。
 * 玩家站在虚空里时 AABB 通常覆盖 1~2 格，但蜘蛛/马/掉落中的实体、
 * 或贴着两格交界的玩家会覆盖更多格 —— 每格都扣 20 点，
 * 等于<b>同一 tick 内被扣 N 次</b>，与规格「每 tick 固定承受高额虚空伤害」不符，
 * 也让「高额」变成「随包围盒大小浮动的随机值」。</p>
 *
 * <p>所以本类用<b>每实体的 gameTime 标记</b>去重：标记记的是「上一次结算伤害的游戏时刻」，
 * 同一 tick 的后续回调只做速度清零、不再扣血。这<b>不是</b>冷却 ——
 * 它只合并「同一 tick 内的多次回调」，下一 tick 的标记自然不等，伤害照常结算。
 * 换言之：</p>
 * <ul>
 *   <li>冷却（旧实现）：{@code now - last < 10} 才算重复 → 每 10 tick 才疼一次（已被删除）；</li>
 *   <li>本实现：{@code last == now} 才算重复 → <b>每 tick 恰好一次</b>，与覆盖格数无关。</li>
 * </ul>
 *
 * <p>标记存在 {@code getPersistentData()} 里而不是静态 Map：实体被移除/重载时标记随实体
 * 一起消失，不需要任何过期回收，也不会因为长期开服而增长。</p>
 */
public class VoidSpaceBlock extends Block {

    /**
     * 每次触发的伤害点数。
     *
     * <p>「高额」按规格取 {@value #HURT_DAMAGE}（= 10 颗心）：无装甲玩家一 tick 必死，
     * 不存在「站在虚空里慢慢磨」的余地。放在常量里而不是写死，是为了调平衡时只有一个地方要看。</p>
     */
    private static final float HURT_DAMAGE = 20.0F;

    /**
     * 每实体「上次结算伤害的 gameTime」标记键。
     *
     * <p>只用于合并<b>同一 tick 内</b>的多次 {@code entityInside} 回调
     * （AABB 覆盖多格时原版会每格调一次）。<b>不是冷却</b>：
     * 值相等才跳过，下一 tick 必然不等 → 每 tick 恰好一次伤害。</p>
     */
    private static final String LAST_HURT_TICK_KEY = "voidcore.void_space_last_hurt_tick";

    public VoidSpaceBlock(Properties properties) {
        super(properties);
    }

    /**
     * 该方块状态是否是<b>任一</b>虚空变体（普通虚空 或 可站立虚空）。
     *
     * <h2>为什么要有一个统一的判定入口</h2>
     *
     * <p>2026-12 起虚空有两个变体（见 {@link StandableVoidSpaceBlock}），
     * 语义上都是「这一格已经是虚空了」。但代码里原本有 6 处
     * {@code state.is(ModBlocks.VOID_SPACE.get())} 判定，每一处都代表
     * 「这一格已被转化」这个含义 —— 全部改成两变体的 {@code ||} 是对的，
     * 但散在 6 个地方写两遍就是 6 个会各自漂移的地方。</p>
     *
     * <p>所以收敛成这一个方法。<b>规则：凡是问「这是不是虚空」，一律用它，
     * 不要自己写 {@code .is(...)}</b>。手杖、还原、巡检、雾判据全部走这里。</p>
     */
    public static boolean isVoid(BlockState state) {
        return state.is(dev.voidcore.registry.ModBlocks.VOID_SPACE.get())
                || state.is(dev.voidcore.registry.ModBlocks.VOID_SPACE_STANDABLE.get());
    }

    /** 相邻虚空格共享的面不渲染。 */
    @Override
    protected boolean skipRendering(BlockState state, BlockState neighbor, Direction side) {
        return neighbor.getBlock() instanceof VoidSpaceBlock;
    }

    /**
     * 实体在虚空格内：<b>每 tick 结算一次</b>高额虚空伤害，并把速度清零。
     *
     * <p>调用时机由原版保证：{@code Entity#move} 在位移结算后调用
     * {@code tryCheckInsideBlocks → checkInsideBlocks}（{@code Entity:716}），
     * 它遍历实体包围盒覆盖的每一格并调用 {@code BlockState#entityInside}。
     * 也就是说<b>站在虚空里每 tick 至少触发一次</b>，正是本规格要的频率。</p>
     *
     * <p><b>包围盒覆盖多格时会被同一 tick 调用多次</b>（每格一次）。
     * 伤害用 {@link #LAST_HURT_TICK_KEY} 的 gameTime 标记去重，保证
     * <b>每 tick 恰好一次</b>高额伤害，不随覆盖格数累计；
     * 而<b>速度清零与 hurtMarked 每次回调都执行</b> —— 它们没有副作用，
     * 且越早生效越好（避免某一格的回调被跳过时实体仍带着旧速度飘出去）。</p>
     */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        // ⓪ 收回期豁免：本格若属于某个「正在收回」的侵蚀领域，就<b>不冻结、不伤害</b>。
        //
        // 这不是优化，而是收回能否成功的前提：VoidTerrain.restore 在格内有实体时
        // （!isUnobstructed）拒绝还原，而本类的冻结又让实体永远走不出去 ——
        // 两条规格直接冲突，结果是那一格永久留在虚空。放开后占用者能外移，
        // 领域的重试才还得上。范围严格限定在「正在收回的领域 + 它自己转化的格」，
        // 所以手杖造的虚空、其他仍在维持的领域、以及扩张/维持期的领域行为完全不变。
        //
        // 必须带上 serverLevel：BlockPos 不含维度，只按坐标匹配会让「另一个维度同坐标
        // 正在收回的领域」把这里的冻结/伤害也解除掉。
        if (VoidErosionService.suppressesEffectAt(serverLevel, pos)) {
            return;
        }

        // ① 穿齐整套虚空装甲：领域对其<b>完全没有影响</b> —— 既不冻结也不伤害。
        //
        // 判定必须排在速度清零之前：整套装甲是「免疫这个领域」，不是「免伤但仍被冻住」。
        // 冻结会把玩家钉死在虚空格里，而领域收回时 VoidTerrain.restore 在格内有实体时
        // （!isUnobstructed）拒绝还原 —— 冻住一个免疫者反而会让收回留洞。
        if (entity instanceof Player armored && VoidArmorItem.isFullSet(armored)) {
            return;
        }

        // 其余实体一律冻结，创造/旁观也在内：伤害豁免不应跳过运动冻结。
        entity.setDeltaMovement(Vec3.ZERO);
        entity.hurtMarked = true;

        // ② 创造模式与旁观者免受伤害，但仍保持冻结。
        if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return;
        }
        if (entity.isSpectator()) {
            return;
        }

        // ③ 只对活着的实体结算伤害；非 LivingEntity（掉落物、船）只清速度。
        if (!(entity instanceof LivingEntity living) || living.isDeadOrDying()) {
            return;
        }

        long now = serverLevel.getGameTime();
        var data = entity.getPersistentData();
        // 同一 tick 的后续回调：伤害已结算过，跳过（速度已在上面清零）。
        // 注意判定是「相等」而不是「差值小于某个间隔」—— 那样就又变回冷却了。
        if (data.contains(LAST_HURT_TICK_KEY) && data.getLong(LAST_HURT_TICK_KEY) == now) {
            return;
        }

        DamageSource source = VoidDamageSources.voidErosion(serverLevel);
        if (living.isInvulnerableTo(source)) {
            // 兜底：和平模式 / 其它模组的无敌。速度已清零，不再扣血。
            return;
        }
        // 先记标记再结算：hurt 内部可能触发死亡与其它监听器，
        // 若它们间接再次进入本方法，标记必须已经就位。
        data.putLong(LAST_HURT_TICK_KEY, now);
        living.hurt(source, HURT_DAMAGE);
    }

    /** 供测试/诊断：单次伤害值（避免各处硬编码）。 */
    public static float hurtDamage() {
        return HURT_DAMAGE;
    }
}
