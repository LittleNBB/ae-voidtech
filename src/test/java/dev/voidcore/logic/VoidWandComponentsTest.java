package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.wand.VoidWandComponents.Logic;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Logic} 组件读写规则的纯 JDK 回归。
 *
 * <p>真实 {@code ItemStack} 适配层仍由源码契约覆盖；这里用字符串存储验证
 * 「缺失组件回空、空集合移除组件、空栈无操作」这三条在迁移后保持不变。</p>
 */
class VoidWandComponentsTest {

    @Test
    @DisplayName("缺失存储、空栈或空组件统一返回空值")
    void readFallsBackToEmptyValue() {
        Logic.Store<String> missing = new MemoryStore(false, "ignored");
        assertEquals("empty", Logic.read(missing, "empty"));
        assertEquals("empty", Logic.read(null, "empty"));

        Logic.Store<String> emptyComponent = new MemoryStore(true, null);
        assertEquals("empty", Logic.read(emptyComponent, "empty"));

        Logic.Store<String> present = new MemoryStore(true, "plugins");
        assertEquals("plugins", Logic.read(present, "empty"));
    }

    @Test
    @DisplayName("写空值时移除组件而不是写入空组件")
    void writeEmptyRemovesComponent() {
        MemoryStore store = new MemoryStore(true, "old");

        Logic.write(store, null, String::isEmpty);
        assertEquals(1, store.removes);
        assertEquals(0, store.writes.size());

        Logic.write(store, "", String::isEmpty);
        assertEquals(2, store.removes);
        assertEquals(0, store.writes.size());
    }

    @Test
    @DisplayName("写非空值只写一次；空栈/缺失存储完全无操作")
    void writeNonEmptyWritesOnce() {
        MemoryStore store = new MemoryStore(true, "old");
        Logic.write(store, "new", String::isEmpty);
        assertEquals(List.of("new"), store.writes);
        assertEquals(0, store.removes);

        MemoryStore absent = new MemoryStore(false, "old");
        Logic.write(absent, "new", String::isEmpty);
        assertTrue(absent.writes.isEmpty());
        assertEquals(0, absent.removes);

        Logic.write(null, "new", String::isEmpty);
    }

    private static final class MemoryStore implements Logic.Store<String> {
        private final boolean available;
        private String value;
        private int removes;
        private final List<String> writes = new ArrayList<>();

        private MemoryStore(boolean available, String value) {
            this.available = available;
            this.value = value;
        }

        @Override
        public boolean present() {
            return this.available;
        }

        @Override
        public String read() {
            return this.value;
        }

        @Override
        public void write(String value) {
            this.writes.add(value);
        }

        @Override
        public void remove() {
            this.removes++;
        }
    }
}
