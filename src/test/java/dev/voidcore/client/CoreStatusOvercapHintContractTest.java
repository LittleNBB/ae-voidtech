package dev.voidcore.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 联系度中性提示与编织自身加成的源码接线回归，无需启动客户端。 */
class CoreStatusOvercapHintContractTest {

    @Test
    @DisplayName("时代二编织满额与时代三编织未满均使用时代许可中性提示")
    void contactHintIsIndependentOfWeavingState() throws IOException {
        String source = Files.readString(Path.of(
                "src/main/java/dev/voidcore/client/CoreStatusPanel.java"), StandardCharsets.UTF_8);
        int hintStart = source.indexOf("List<Component> tip = new ArrayList<>(2);");
        int hintEnd = source.indexOf("addHover(innerLeft, rowY - 1, rowW, 10, tip);", hintStart);
        assertTrue(hintStart >= 0 && hintEnd > hintStart, "必须找到联系度悬浮提示段");
        String contactHint = source.substring(hintStart, hintEnd);
        assertTrue(contactHint.contains(
                "tip.add(Component.translatable(\"gui.voidcore.weaving.tip.limit\"));"),
                "联系度必须统一使用时代三身份许可的中性说明");
        assertFalse(contactHint.contains("if ("), "中性说明应在各种时代与编织状态下直接显示");
        assertFalse(contactHint.contains("status.weaving"), "编织投入不得决定超限提示");
        assertFalse(contactHint.contains("weavingBonusComplete"), "编织完成不得决定超限提示");
        assertFalse(contactHint.contains("structure.weaving_ring.contact_hint"),
                "编织自身加成提示仅用于编织行");
        assertFalse(source.contains("weavingLimitLifted"), "编织完成条件应按自身加成命名");
        assertTrue(source.contains("if (weavingBonusComplete(status))"),
                "编织行继续按完成状态展示自身加成");
    }
}
