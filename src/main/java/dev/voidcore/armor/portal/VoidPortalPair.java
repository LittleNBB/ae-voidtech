package dev.voidcore.armor.portal;

import dev.voidcore.logic.VoidPortalRules;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 一对虚空传送门（<b>不可变</b>值对象）。
 *
 * <h2>为什么是「门对」而不是「单个门」</h2>
 *
 * <p>需求是「同一玩家同一时间最多一对」。把两端做成一个对象，上限就<b>不可能</b>被绕过 ——
 * 不存在「只删了一端」的中间态，也不存在「两端分属不同玩家」的越权路径。</p>
 *
 * <h2>门的姿态：底点 + 朝向</h2>
 *
 * <p>一扇门由「底点中心」与「朝向 yaw」描述。不存四角坐标的理由：玩家建造/瞄准的落点是点，
 * 而门面是由该点与朝向推导出来的（宽高是常量）。这样存档只有 8 个数字，
 * 换渲染或改尺寸时也不用迁移旧存档。</p>
 *
 * <h2>固定（fixed）与到期</h2>
 *
 * <p>{@code fixed == false} 的门对只在内存里活 {@link VoidPortalRules#UNFIXED_LIFETIME_TICKS}
 * （60 秒），到期自动消失；只有玩家主动「固定」之后才写入存档
 * （见 {@link VoidPortalSavedData}）。这条规则的目的：世界里不会因为玩家随手一开
 * 而永久堆积传送门，但玩家明确要用的那一对不会自己消失。</p>
 *
 * @param owner        所有者；只有他能固定/拆除，也只有他能穿过
 * @param dimension    两端所在维度（<b>两端必须同维度</b>）
 * @param a            入口端（玩家身前那扇）
 * @param b            出口端（准星所指那扇）
 * @param placedTick   创建时的游戏时刻，用于未固定门的到期判定
 * @param fixed        是否已固定（决定「是否进存档」与「是否会到期」）
 */
public record VoidPortalPair(
        java.util.UUID owner,
        ResourceLocation dimension,
        Side a,
        Side b,
        long placedTick,
        boolean fixed) {

    /** 一扇门的姿态：底点中心 + 朝向。 */
    public record Side(double x, double y, double z, float yaw) {

        /** 底点（作为 {@link VoidPortalRules.Point}，便于纯逻辑判定）。 */
        public VoidPortalRules.Point point() {
            return new VoidPortalRules.Point(this.x, this.y, this.z);
        }

        /** 底点（Minecraft 向量）。 */
        public Vec3 vec() {
            return new Vec3(this.x, this.y, this.z);
        }

        /** 朝向单位向量（水平面）。 */
        public Vec3 forward() {
            double[] f = VoidPortalRules.forward(this.yaw);
            return new Vec3(f[0], 0.0D, f[1]);
        }

        /**
         * 出口落点：底点沿朝向推出 {@code forwardOffset}，再上抬 0.1。
         *
         * <p>上抬是必要的：门底与地面同高时，直接把玩家放在 y 上会让他的碰撞盒
         * 与地面重叠，原版会把「嵌进方块」的玩家往上顶一格，表现为落地抖一下。</p>
         */
        public Vec3 exitPosition(double forwardOffset) {
            var exit = VoidPortalRules.exitPoint(point(), yaw, forwardOffset);
            return new Vec3(exit.x(), exit.y(), exit.z());
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putDouble("x", this.x);
            tag.putDouble("y", this.y);
            tag.putDouble("z", this.z);
            tag.putFloat("yaw", this.yaw);
            return tag;
        }

        @Nullable
        public static Side load(@Nullable CompoundTag tag) {
            if (tag == null || !tag.contains("x")) {
                return null;
            }
            return new Side(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"), tag.getFloat("yaw"));
        }
    }

    /** 两端间距的平方（格²）。 */
    public double separationSqr() {
        return VoidPortalRules.distanceSqr(this.a.point(), this.b.point());
    }

    /** 是否已到期（未固定且超过存活时长）。 */
    public boolean expired(long nowTick) {
        return VoidPortalRules.expired(nowTick, this.placedTick, this.fixed);
    }

    /** 玩家是否正站在某一端的触发盒里。 */
    public boolean insideEitherSide(Vec3 position) {
        return VoidPortalRules.insideTrigger(this.a.point(), position.x, position.y, position.z)
                || VoidPortalRules.insideTrigger(this.b.point(), position.x, position.y, position.z);
    }

    /** 返回沿本地轨迹正向穿过的门端。 */
    @Nullable
    public Boolean passageAt(Vec3 previous, Vec3 current) {
        var start = new VoidPortalRules.Point(previous.x, previous.y, previous.z);
        var end = new VoidPortalRules.Point(current.x, current.y, current.z);
        if (VoidPortalRules.crossesEntrance(a.point(), a.yaw(), start, end)) return true;
        if (VoidPortalRules.crossesEntrance(b.point(), b.yaw(), start, end)) return false;
        return null;
    }

    /** 玩家站在 A 端返回 {@code true}，站在 B 端返回 {@code false}；都不在返回 {@code null}。 */
    @Nullable
    public Boolean entryAt(Vec3 position) {
        boolean inA = VoidPortalRules.insideTrigger(this.a.point(), position.x, position.y, position.z);
        boolean inB = VoidPortalRules.insideTrigger(this.b.point(), position.x, position.y, position.z);
        if (inA && inB) {
            // 两端重叠时无法判定方向：交给调用方按「不传送」处理，避免把玩家在两端之间来回弹。
            return null;
        }
        if (inA) {
            return Boolean.TRUE;
        }
        return inB ? Boolean.FALSE : null;
    }

    /** 该维度是否匹配某个 level。 */
    public boolean matches(Level level) {
        return level != null && level.dimension().location().equals(this.dimension);
    }

    public VoidPortalPair withFixed(boolean nowFixed) {
        return new VoidPortalPair(this.owner, this.dimension, this.a, this.b, this.placedTick, nowFixed);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("owner", this.owner);
        tag.putString("dimension", this.dimension.toString());
        tag.put("a", this.a.save());
        tag.put("b", this.b.save());
        tag.putLong("placed", this.placedTick);
        tag.putBoolean("fixed", this.fixed);
        return tag;
    }

    /** 从存档读回；任何字段缺失或不合法都返回 {@code null}（调用方丢弃这一条，不要抛异常）。 */
    @Nullable
    public static VoidPortalPair load(@Nullable CompoundTag tag, HolderLookup.Provider registries) {
        if (tag == null || !tag.contains("owner") || !tag.contains("dimension")) {
            return null;
        }
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("dimension"));
        if (dimension == null) {
            return null;
        }
        Side a = Side.load(tag.getCompound("a"));
        Side b = Side.load(tag.getCompound("b"));
        if (a == null || b == null) {
            return null;
        }
        return new VoidPortalPair(tag.getUUID("owner"), dimension, a, b, tag.getLong("placed"),
                tag.getBoolean("fixed"));
    }
}
