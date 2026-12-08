package dev.voidcore.upgrade.net;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialPreviewContractTest {
    private static final Path JAVA = Path.of("src/main/java/dev/voidcore");

    @Test
    void replyIsRegisteredForTheCurrentClientMenu() throws IOException {
        String sender = code("upgrade/net/UpgradeTreeSyncSender.java");
        assertTrue(sender.contains("registrar.playToClient(")
                && sender.contains("MaterialPreviewPayload.TYPE")
                && sender.contains("MaterialPreviewPayload::handle"));
        String payload = code("structure/MaterialPreviewPayload.java");
        assertFalse(payload.contains("import net.minecraft.client"));
        assertTrue(payload.contains("context.player().containerMenu"));
        assertTrue(payload.contains("acceptConstructionPreview(payload.containerId(), payload.preview())"));
    }

    @Test
    void cachedReplyBelongsToTheRequestedTargetAndCore() throws IOException {
        String menu = code("menu/UpgradeTreeMenu.java");
        assertTrue(menu.contains("previewCache.get(target)"));
        assertTrue(menu.contains("cached.core() == core"));
        assertTrue(menu.contains("previewCache.put(target,"));
    }

    @Test
    void materialShortageOnlySimulatesExtraction() throws IOException {
        String engine = code("structure/StructureConstruction.java");
        int start = engine.indexOf("private int missingAmount(");
        assertTrue(start >= 0);
        int end = engine.indexOf("\n    }", start);
        String shortage = engine.substring(start, end);
        assertTrue(shortage.contains("Actionable.SIMULATE"));
        assertFalse(shortage.contains("Actionable.MODULATE"));
        assertFalse(shortage.contains("removeItem("));
    }

    /**
     * 目标编码是<b>显式三分支</b>，不是「非 2 即球体」。
     *
     * <h2>为什么这条必须存在</h2>
     * <p>旧写法的 decode 是 {@code code == TARGET_RING ? RING : SPHERE}。加上虚境编织环后，
     * 同一个兜底会把编码 3 解成球体 —— 玩家点「编织环的材料」看到的是球体的标题与球体的缺料，
     * 而服务端认为它发的是编织环。这种错法不会崩、不会报错，只会让人怀疑自己点错了按钮。
     * 所以这里直接断言源码里<b>三个常量</b>与<b>非法值抛 DecoderException</b>都在。</p>
     */
    @Test
    void targetEncodingIsThreeWayAndRejectsUnknown() throws IOException {
        String payload = code("structure/MaterialPreviewPayload.java");
        assertTrue(payload.contains("TARGET_SPHERE = 1"), "1 = 球体");
        assertTrue(payload.contains("TARGET_RING = 2"), "2 = 物质转换环");
        assertTrue(payload.contains("TARGET_WEAVING_RING = 3"), "3 = 虚境编织环");
        assertTrue(payload.contains("case TARGET_WEAVING_RING -> StructureConstruction.Target.WEAVING_RING"),
                "decode 必须把 3 解成 WEAVING_RING");
        assertTrue(payload.contains("case SPHERE -> TARGET_SPHERE")
                        && payload.contains("case RING -> TARGET_RING")
                        && payload.contains("case WEAVING_RING -> TARGET_WEAVING_RING"),
                "encode 必须是穷举 switch（新增目标时编译报错，而不是静默落进球体）");
        assertTrue(payload.contains("DecoderException"),
                "未知目标编码必须断开连接（DecoderException），不许退回球体");
        // 材料行数上限的守卫必须仍在（坏包不能撑爆分配）。
        assertTrue(payload.contains("MAX_MATERIALS"), "材料行数上限必须保留");
    }

    /** 建造/预演按钮 id 必须是 0..6，且编织环是显式新增的两位。 */
    @Test
    void constructionButtonIdsPinOldAndNewValues() throws IOException {
        String menu = code("menu/UpgradeTreeMenu.java");
        assertTrue(menu.contains("BUILD_SPHERE_BUTTON = 0"));
        assertTrue(menu.contains("BUILD_RING_BUTTON = 1"));
        assertTrue(menu.contains("STOP_CONSTRUCTION_BUTTON = 2"));
        assertTrue(menu.contains("PREVIEW_SPHERE_BUTTON = 3"));
        assertTrue(menu.contains("PREVIEW_RING_BUTTON = 4"));
        assertTrue(menu.contains("BUILD_WEAVING_RING_BUTTON = 5"));
        assertTrue(menu.contains("PREVIEW_WEAVING_RING_BUTTON = 6"));
        // 允许清单与分派都必须认这两位，否则服务端会静默丢弃点击。
        assertTrue(menu.contains("id != BUILD_WEAVING_RING_BUTTON")
                        && menu.contains("id != PREVIEW_WEAVING_RING_BUTTON"),
                "clickMenuButton 的允许清单必须包含编织环两位");
        assertTrue(menu.contains("case BUILD_WEAVING_RING_BUTTON -> beginConstruction("),
                "建造按钮必须分派到 beginConstruction");
        assertTrue(menu.contains("case PREVIEW_WEAVING_RING_BUTTON -> previewConstruction("),
                "预演按钮必须分派到 previewConstruction");
        // 建造读数槽的目标编码：1/2 不变、3 新增。
        assertTrue(menu.contains("TARGET_CODE_SPHERE = 1"));
        assertTrue(menu.contains("TARGET_CODE_RING = 2"));
        assertTrue(menu.contains("TARGET_CODE_WEAVING_RING = 3"));
        assertTrue(menu.contains("case TARGET_CODE_WEAVING_RING -> StructureConstruction.Target.WEAVING_RING"),
                "decodeTarget(3) 必须是编织环");
    }

    /**
     * 协议版本必须与「29 槽 + 目标编码 3」这次改动同步升到 11。
     *
     * <p>同一条通道上的两处改动（多一份结构报告、多一个建造目标）都会让旧客户端
     * 静默解出半套数据：槽不够 → 编织环永远「检测中」；目标编码兜底 → 编织环的材料
     * 画在球体标题下。版本号是唯一能在握手期挡住它的开关，所以这里钉住字面值。
     */
    @Test
    void protocolVersionTracksTheWeavingRingWireChange() throws IOException {
        String payload = code("upgrade/net/UpgradeTreeSyncPayload.java");
        assertTrue(payload.contains("PROTOCOL_VERSION = \"11\""),
                "数据槽 24 → 29（编织进度 / 结晶返还 / 待领取结晶）：PROTOCOL_VERSION 必须升到 \"11\"");
        String sender = code("upgrade/net/UpgradeTreeSyncSender.java");
        assertTrue(sender.contains("event.registrar(UpgradeTreeSyncPayload.PROTOCOL_VERSION)"),
                "发送器必须读共享常量 —— 只改一处等于没升号");
    }

    private static String code(String relative) throws IOException {
        return Files.readString(JAVA.resolve(relative))
                .replace("\r\n", "\n")
                .replaceAll("(?s)/\\*.*?\\*/|(?m)//[^\\r\\n]*", "");
    }
}
