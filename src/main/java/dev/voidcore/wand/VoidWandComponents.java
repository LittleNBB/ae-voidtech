package dev.voidcore.wand;

import dev.voidcore.registry.ModDataComponents;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空手杖的 ItemStack 数据组件读写适配器。
 *
 * <p>手杖插件计数保存在 {@link ModDataComponents#VOID_WAND_PLUGINS} 组件里。
 * 本类只负责「从物品栈读组件 / 把组件写回物品栈」这一层平台适配：
 * 交互、斩击服务和手杖工作台都通过这里访问组件，不再各自直接碰
 * {@link ItemStack#get} 与 {@link ItemStack#remove}。{@link VoidWandPlugins}
 * 仍然只承担不可变计数快照与 codec 值对象的责任。</p>
 *
 * <p>空组件语义保持不变：没有组件、空物品栈或空插件集合统一表现为
 * {@link VoidWandPlugins#EMPTY}；写空集合时移除整个组件，不给每根手杖
 * 留一个无意义的空组件。</p>
 */
public final class VoidWandComponents {

    private VoidWandComponents() {
    }

    /** 读插件计数：没有组件或物品栈为空时返回空快照。 */
    public static VoidWandPlugins readPlugins(@Nullable ItemStack stack) {
        return Logic.read(new ItemStackStore(stack), VoidWandPlugins.EMPTY);
    }

    /** 写插件计数：空集合移除组件；空物品栈保持无操作。 */
    public static void writePlugins(@Nullable ItemStack stack, @Nullable VoidWandPlugins plugins) {
        Logic.write(new ItemStackStore(stack), plugins, VoidWandPlugins::isEmpty);
    }

    /** 手杖是否至少装了一颗射程插件（斩击能力的唯一前置条件）。 */
    public static boolean hasRangePlugin(@Nullable ItemStack stack) {
        return readPlugins(stack).count(VoidWandPlugin.RANGE) > 0;
    }

    /**
     * 与平台无关的组件读写规则。
     *
     * <p>单独抽出来是为了让 test 源集（零 Minecraft 依赖）能直接验证
     * 「缺失组件回空、空集合移除组件、空栈无操作」这些容易在迁移中丢掉的语义；
     * 生产路径使用下面私有的 {@link ItemStackStore} 适配真实的 {@link ItemStack}。</p>
     */
    public static final class Logic {

        /** 最小存储抽象：只表达读写与移除，不暴露任何 Minecraft 类型。 */
        public interface Store<V> {
            boolean present();

            @Nullable
            V read();

            void write(V value);

            void remove();
        }

        private Logic() {
        }

        /** 读值：存储不存在、物品栈为空或组件缺失时返回 {@code empty}。 */
        public static <V> V read(@Nullable Store<V> store, V empty) {
            if (store == null || !store.present()) {
                return empty;
            }
            V value = store.read();
            return value == null ? empty : value;
        }

        /** 写值：空值或空集合移除组件，其余值写入组件；不存在/空栈保持无操作。 */
        public static <V> void write(@Nullable Store<V> store, V value, Predicate<V> empty) {
            if (store == null || !store.present()) {
                return;
            }
            if (value == null || empty.test(value)) {
                store.remove();
            } else {
                store.write(value);
            }
        }
    }

    /** 真实 ItemStack 到纯逻辑存储抽象的适配。 */
    private static final class ItemStackStore implements Logic.Store<VoidWandPlugins> {
        @Nullable
        private final ItemStack stack;

        private ItemStackStore(@Nullable ItemStack stack) {
            this.stack = stack;
        }

        @Override
        public boolean present() {
            return this.stack != null && !this.stack.isEmpty();
        }

        @Override
        public VoidWandPlugins read() {
            return this.stack == null ? null : this.stack.get(ModDataComponents.VOID_WAND_PLUGINS.get());
        }

        @Override
        public void write(VoidWandPlugins value) {
            if (this.stack != null) {
                this.stack.set(ModDataComponents.VOID_WAND_PLUGINS.get(), value);
            }
        }

        @Override
        public void remove() {
            if (this.stack != null) {
                this.stack.remove(ModDataComponents.VOID_WAND_PLUGINS.get());
            }
        }
    }
}
