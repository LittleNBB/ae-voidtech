package dev.voidcore.blockentity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 发电核心化学品处理器与中立端口视图的直接行为测试（纯 JDK + JUnit，不加载 Minecraft）。
 *
 * <p>{@link PowerCoreBlockEntity.ChemicalHandlerSlot} 是 {@link PowerCoreBlockEntity} 四个
 * 公开化学品访问方法唯一委托的纯 JDK 缓存逻辑；BE 本身继承 MC 类，而项目 test 源集保持零 MC
 * 依赖，无法直接构造 BE。所以这里直接验证这个最小测试接缝，不用源码文本断言代替行为。</p>
 */
@DisplayName("发电核心化学品缓存与端口视图")
class PowerCoreChemicalHandlerSlotTest {

    /** 纯 JDK 的端口视图替身；真实运行期由兼容层的处理器实现同一视图接口。 */
    private interface PortView {
    }

    /** 同时充当能力处理器（Object 缓存）与中立端口视图的最小假处理器。 */
    private static final class FakeHandler implements PortView {
        private final String label;

        private FakeHandler(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return "FakeHandler(" + this.label + ")";
        }
    }

    /** 独立注入端口（不是能力处理器缓存）的替身。 */
    private static final class IndependentPort implements PortView {
        @Override
        public String toString() {
            return "IndependentPort";
        }
    }

    private static PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> newSlot() {
        return new PowerCoreBlockEntity.ChemicalHandlerSlot<>(PortView.class);
    }

    @Test
    @DisplayName("初始时处理器与端口均为空")
    void initiallyEmpty() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        assertNull(slot.handler());
        assertNull(slot.port());
    }

    @Test
    @DisplayName("挂上处理器后重复查询返回同一实例，中立端口派生自同一实例")
    void repeatedQueryReturnsSameInstance() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler handler = new FakeHandler("a");

        slot.setHandler(handler);

        assertSame(handler, slot.handler());
        assertSame(handler, slot.handler());
        assertSame(handler, slot.port());
        assertSame(handler, slot.port());
    }

    @Test
    @DisplayName("不提供端口视图的处理器仍可缓存，但不派生中立端口")
    void nonPortHandlerDoesNotDerivePort() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        Object opaqueHandler = new Object();

        slot.setHandler(opaqueHandler);

        assertSame(opaqueHandler, slot.handler());
        assertNull(slot.port());
    }

    @Test
    @DisplayName("同一实例再次设置为端口时不重复保存，仍由处理器缓存作为唯一权威引用")
    void sameInstancePortIsNotStoredTwice() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler handler = new FakeHandler("same");
        slot.setHandler(handler);

        slot.setPort(handler);

        assertSame(handler, slot.handler());
        assertSame(handler, slot.port());
    }

    @Test
    @DisplayName("先设置端口再挂上同一处理器时也去重，只保留处理器缓存")
    void sameInstanceRegisteredAsHandlerAfterPortIsDeduplicated() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler handler = new FakeHandler("same-reversed");
        slot.setPort(handler);

        slot.setHandler(handler);

        assertSame(handler, slot.handler());
        assertSame(handler, slot.port());
    }

    @Test
    @DisplayName("换入新处理器后处理器与端口都不再返回旧实例")
    void replacingHandlerDropsOldReference() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler oldHandler = new FakeHandler("old");
        FakeHandler newHandler = new FakeHandler("new");
        slot.setHandler(oldHandler);

        slot.setHandler(newHandler);

        assertSame(newHandler, slot.handler());
        assertSame(newHandler, slot.port());
    }

    @Test
    @DisplayName("同一实例去重后再换入新处理器，端口也跟随新处理器")
    void replacingHandlerAfterSameInstanceDedupeUsesNewHandler() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler first = new FakeHandler("first-deduped");
        FakeHandler second = new FakeHandler("second-after-dedupe");
        slot.setHandler(first);
        slot.setPort(first);

        slot.setHandler(second);

        assertSame(second, slot.handler());
        assertSame(second, slot.port());
    }

    @Test
    @DisplayName("独立注入端口保持优先，能力处理器换入不会覆盖它")
    void independentPortKeepsPriority() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler handler = new FakeHandler("capability");
        IndependentPort independent = new IndependentPort();
        slot.setHandler(handler);

        slot.setPort(independent);

        assertSame(independent, slot.port());
        assertSame(handler, slot.handler());

        FakeHandler replacement = new FakeHandler("replacement");
        slot.setHandler(replacement);

        assertSame(independent, slot.port());
        assertSame(replacement, slot.handler());
    }

    @Test
    @DisplayName("清空端口同时清掉独立端口与处理器缓存，旧实例不会从另一条路径复活")
    void clearingPortDropsBothReferences() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler cached = new FakeHandler("cached");
        IndependentPort independent = new IndependentPort();
        slot.setHandler(cached);
        slot.setPort(independent);

        slot.setPort(null);

        assertNull(slot.handler());
        assertNull(slot.port());
        assertNull(slot.handler());
        assertNull(slot.port());
    }

    @Test
    @DisplayName("清空后再挂新处理器只返回新实例，不会复活已清掉的旧处理器")
    void newHandlerAfterClearDoesNotReviveOldInstance() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler oldHandler = new FakeHandler("old-after-clear");
        FakeHandler fresh = new FakeHandler("fresh");
        slot.setHandler(oldHandler);
        slot.setPort(null);

        slot.setHandler(fresh);

        assertSame(fresh, slot.handler());
        assertSame(fresh, slot.port());
    }

    @Test
    @DisplayName("没有独立端口时清空处理器会同时让端口变为空")
    void clearingHandlerAlsoClearsDerivedPort() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        slot.setHandler(new FakeHandler("only-handler"));

        slot.setHandler(null);

        assertNull(slot.handler());
        assertNull(slot.port());
    }

    @Test
    @DisplayName("有独立端口时清空能力处理器不会回退或丢失独立端口")
    void clearingHandlerKeepsIndependentPort() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        IndependentPort independent = new IndependentPort();
        slot.setHandler(new FakeHandler("capability"));
        slot.setPort(independent);

        slot.setHandler(null);

        assertNull(slot.handler());
        assertSame(independent, slot.port());
    }

    @Test
    @DisplayName("换入新的独立端口后不再返回旧独立端口，也不影响能力处理器缓存")
    void replacingIndependentPortDropsOldPort() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> slot = newSlot();
        FakeHandler handler = new FakeHandler("capability");
        IndependentPort oldIndependent = new IndependentPort();
        IndependentPort newIndependent = new IndependentPort();
        slot.setHandler(handler);
        slot.setPort(oldIndependent);

        slot.setPort(newIndependent);

        assertSame(newIndependent, slot.port());
        assertSame(handler, slot.handler());
    }

    @Test
    @DisplayName("两个核心的缓存槽互不共享：各存各的处理器与独立端口")
    void twoCoreSlotsAreIsolated() {
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> first = newSlot();
        PowerCoreBlockEntity.ChemicalHandlerSlot<PortView> second = newSlot();
        FakeHandler firstHandler = new FakeHandler("first-core");
        FakeHandler secondHandler = new FakeHandler("second-core");

        first.setHandler(firstHandler);
        second.setHandler(secondHandler);

        assertSame(firstHandler, first.handler());
        assertSame(firstHandler, first.port());
        assertSame(secondHandler, second.handler());
        assertSame(secondHandler, second.port());

        second.setPort(null);

        assertSame(firstHandler, first.handler());
        assertSame(firstHandler, first.port());
        assertNull(second.handler());
        assertNull(second.port());
    }
}
