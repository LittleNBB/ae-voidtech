package dev.voidcore.world;

import dev.voidcore.VoidCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

/**
 * 虚空伤害来源（<b>本模组专用伤害类型</b>）。
 *
 * <h2>为什么必须有自己的伤害类型</h2>
 *
 * <p>规格要求 {@code VoidSpaceBlock} 内的实体<b>每 tick</b> 承受固定高额伤害。
 * 原版 {@code LivingEntity#hurt} 有一道无敌帧（{@code invulnerableTime > 10} 时只补差额，
 * 见 {@code LivingEntity:1162}），每次成功受伤都会把 {@code invulnerableTime} 置 20
 * （{@code LivingEntity:1174} / {@code :1834}）。所以只要沿用 {@code fellOutOfWorld}
 * 这类<b>没打 bypasses_cooldown 标签</b>的类型，「每 tick 伤害」在第二 tick 就会被吃掉。</p>
 *
 * <p>解法是原版自己给持续伤害准备的那条路：给伤害类型打
 * {@code minecraft:bypasses_cooldown} 标签。
 * {@code LivingEntity:1162} 的判定是
 * {@code (float) this.invulnerableTime > 10.0F && !source.is(BYPASSES_COOLDOWN)}，
 * 命中标签就整段跳过无敌帧分支，每 tick 的伤害都完整结算 ——
 * 不必自己扣血、也不必去清 {@code invulnerableTime}（后者会顺带取消玩家刚吃到的
 * 其它伤害的无敌帧，是明显的副作用）。</p>
 *
 * <p>标签文件：{@code data/minecraft/tags/damage_type/bypasses_cooldown.json}
 * 引用 {@code voidcore:void_erosion}；伤害类型本体在
 * {@code data/voidcore/damage_type/void_erosion.json}。</p>
 *
 * <h2>为什么不复用 {@code fellOutOfWorld}</h2>
 *
 * <p>三个理由：① 它没打 bypasses_cooldown，做不到每 tick；② 它带
 * {@code IS_FIRE}? 不，但它属于原版"掉出世界"语义，会让死亡信息显示成
 * 「掉出了这个世界」，与「被虚空侵蚀」不是一回事；③ 虚空装甲的免伤处理器
 * 明确放行/拦截的是不同集合，共用类型会让「哪条伤害该被谁拦」变成隐式约定。</p>
 */
public final class VoidDamageSources {

    /** 虚空侵蚀伤害类型键：{@code voidcore:void_erosion}。 */
    public static final ResourceKey<DamageType> VOID_EROSION =
            ResourceKey.create(Registries.DAMAGE_TYPE, VoidCore.id("void_erosion"));

    private VoidDamageSources() {
    }

    /**
     * 取虚空侵蚀伤害来源。
     *
     * <p>每次调用都现取：{@code DamageSource} 持有的是注册表 holder，
     * 跨维度/跨存档都是同一份注册表，缓存成静态字段在「世界重载」时会拿到旧引用
     * （与 {@code MeFeKey} 的缓存失效同一个坑）。</p>
     */
    public static DamageSource voidErosion(ServerLevel level) {
        return level.damageSources().source(VOID_EROSION);
    }
}
