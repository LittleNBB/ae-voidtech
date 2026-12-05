package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 虚空界膜（中央球体的半透明界面组件）。
 *
 * <h2>为什么继承 {@link TransparentBlock}</h2>
 * <p>{@code TransparentBlock}（1.21.1 源码：{@code net/minecraft/world/level/block/TransparentBlock.java}）
 * 的父类 {@code HalfTransparentBlock} 覆写了 {@code skipRendering(...)}：当两个相邻方块是<b>同一种</b>
 * 方块时，接缝处的面不再绘制。球体表面由大量界膜块拼接而成，没有这条就会出现
 * 「每块膜的两侧都画一遍」的双层叠色。</p>
 *
 * <p>外加它把 {@code getVisualShape} 返回空、{@code getShadeBrightness} 返回 1.0F、
 * {@code propagatesSkylightDown} 返回 true —— 与玻璃一致：不挡视线判定、不吃相邻面阴影、
 * 天光可以透下去。这三条正是「能透过它观察内部结构」需要的。</p>
 *
 * <h2>为什么还要自己声明 CODEC</h2>
 * <p>{@code BlockBehaviour.codec()} 是 {@code protected abstract}，继承父类的
 * {@code TransparentBlock.CODEC} 会让反序列化回来的是 {@code TransparentBlock} 而不是本类。
 * 所以照 {@code PowerCoreBlock} 的做法自带一份（{@code PowerCoreBlock.java:57}）。</p>
 *
 * <h2>透明渲染层不在 Java 里配</h2>
 * <p>「看起来是半透明」这件事由模型 JSON 的 {@code "render_type": "minecraft:translucent"} 决定
 * （NeoForge 在 {@code ExtendedBlockModelDeserializer} 里读这个字段，见
 * {@code net/neoforged/neoforge/client/model/ExtendedBlockModelDeserializer.java:66}）。
 * 本类只负责遮挡与碰撞语义，不碰渲染层。</p>
 *
 * <p><b>当前是占位实现</b>：方块模型是整块 cube，贴图是程序化生成的 16×16 占位图。
 * 真正的膜面弧线、折射与朦胧感属于阶段 2 的 Blockbench 建模工作，不是最终美术。</p>
 */
public class VoidMembraneBlock extends TransparentBlock {

    public static final MapCodec<VoidMembraneBlock> CODEC = simpleCodec(VoidMembraneBlock::new);

    public VoidMembraneBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    /**
     * 1.20.5+ 每个方块子类都要提供 codec。
     *
     * <p>返回类型写具体类 {@code MapCodec<VoidMembraneBlock>}：协变匹配父类的
     * {@code MapCodec<? extends TransparentBlock>}，且 {@code public} 加宽不与 {@code protected} 冲突。</p>
     */
    @Override
    public MapCodec<VoidMembraneBlock> codec() {
        return CODEC;
    }
}
