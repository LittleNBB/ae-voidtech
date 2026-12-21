package dev.voidcore.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code VoidComponentWorkbenchMenu} 输入槽关闭与断线归还的源码契约。
 *
 * <p>测试使用 JDK 与 JUnit 读取生产源码，检查生命周期入口、统一归还路径、
 * 先清空来源再交付的顺序，以及已安装模块与临时输入槽的边界。</p>
 *
 * <p>{@code giveToPlayer} 把整栈交给 {@code placeItemBackInInventory(ItemStack)}
 * 处理入包、溢出掉落和槽位同步。源码契约只能检查菜单对原版 API 的委托，
 * 实际背包与掉落行为需要游戏内验收。</p>
 *
 * <p>真实菜单关闭、断线与背包状态下的容器时序由游戏内验收覆盖。</p>
 */
class VoidComponentWorkbenchReturnContractTest {

    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static String code(String relative) throws Exception {
        String source = Files.readString(JAVA.resolve(relative), StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        return source.replaceAll("(?s)/\\*.*?\\*/|(?m)//[^\\r\\n]*", "");
    }

    private static String menu() throws Exception {
        return code("menu/VoidComponentWorkbenchMenu.java");
    }

    /** 按大括号配对截取方法体，避免依赖缩进或固定换行，也避免匹配到注释里的反例片段。 */
    private static String body(String code, String signature) {
        int start = code.indexOf(signature);
        assertTrue(start >= 0, "缺少方法/类型：" + signature);
        int open = code.indexOf('{', start);
        assertTrue(open >= 0, "找不到方法体起始：" + signature);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open + 1, i);
                }
            }
        }
        throw new AssertionError("方法体括号未闭合：" + signature);
    }

    private static int indexOf(String text, String needle) {
        int index = text.indexOf(needle);
        assertTrue(index >= 0, "缺少结构片段：" + needle);
        return index;
    }

    private static int count(String text, String needle) {
        int total = 0;
        for (int index = text.indexOf(needle); index >= 0; index = text.indexOf(needle, index + needle.length())) {
            total++;
        }
        return total;
    }

    // =====================================================================================
    // 1. 正常关闭
    // =====================================================================================

    @Test
    @DisplayName("正常关闭：removed 先处理光标，再由服务端归还输入槽；先清空来源再交付")
    void normalCloseReturnsPendingInput() throws Exception {
        String menu = menu();
        String removed = body(menu, "public void removed(");

        int superCall = indexOf(removed, "super.removed(player);");
        int serverGuard = indexOf(removed, "player instanceof ServerPlayer");
        int returnCall = indexOf(removed, "returnPendingInput(player);");
        assertTrue(superCall < returnCall,
                "必须先让 AbstractContainerMenu.removed 处理光标栈，再清理独立的输入容器");
        assertTrue(serverGuard < returnCall, "只有 ServerPlayer 才能执行真正的归还，客户端镜像不重复走背包/掉落");
        assertTrue(removed.contains("try {") && removed.contains("} finally {"),
                "用 try/finally 保证原版/其他 mod 的光标处理异常时，输入槽仍会被归还");
        assertFalse(removed.contains("getInventory().add("),
                "removed 不得直接写背包逻辑，否则会绕过唯一交付路径");

        String returnBody = body(menu, "private void returnPendingInput(");
        int clear = indexOf(returnBody, "removeItemNoUpdate(INPUT_CONTAINER_SLOT)");
        int give = indexOf(returnBody, "giveToPlayer(player, pending)");
        assertTrue(clear < give, "必须先清空来源再交付，removed 被重复调用时才不会复制物品");
        assertTrue(returnBody.contains("if (!pending.isEmpty())"),
                "空输入槽必须直接跳过，不产生空栈交付");
    }

    // =====================================================================================
    // 2. 断线
    // =====================================================================================

    @Test
    @DisplayName("断线：PlayerLoggedOutEvent 兜底调用菜单 removed，不依赖原版 doCloseContainer")
    void disconnectReturnsPendingInput() throws Exception {
        String menu = menu();
        assertTrue(menu.contains("@EventBusSubscriber(modid = VoidCore.MODID)"),
                "菜单类必须在游戏总线自动订阅，才能收到 PlayerLoggedOutEvent");

        int method = indexOf(menu, "public static void onPlayerLoggedOut(");
        int annotation = menu.lastIndexOf("@SubscribeEvent", method);
        assertTrue(annotation >= 0 && method - annotation < 80,
                "断线处理器必须带 @SubscribeEvent");

        String handler = body(menu, "public static void onPlayerLoggedOut(");
        int entityCheck = indexOf(handler, "event.getEntity() instanceof ServerPlayer player");
        int menuCheck = indexOf(handler, "player.containerMenu instanceof VoidComponentWorkbenchMenu menu");
        int call = indexOf(handler, "menu.removed(player);");
        assertTrue(entityCheck < call && menuCheck < call,
                "必须先确认服务端玩家且当前菜单正是本菜单，再走统一的 removed 清理");
        assertFalse(handler.contains("returnPendingInput("),
                "断线兜底必须走 removed，才能同时处理光标栈和输入槽；不能只清输入槽");
    }

    // =====================================================================================
    // 3. 背包有空间
    // =====================================================================================

    @Test
    @DisplayName("背包有空间：giveToPlayer 只委托 placeItemBackInInventory，由原版先尝试背包")
    void inventoryHasSpaceUsesInventoryFirst() throws Exception {
        String give = body(menu(), "private void giveToPlayer(");

        assertEquals(1, count(give, "player.getInventory().placeItemBackInInventory(stack);"),
                "整栈必须且只能委托给原版 placeItemBackInInventory");
        assertFalse(give.contains("getInventory().add("),
                "入包处理应集中在原版整栈 API 中");
        assertFalse(give.contains("player.drop("),
                "不得自行掉落；只有原版 API 在确实无空间时才 drop");
        assertFalse(give.contains(".split("),
                "不得自行按最大堆叠拆分；整栈处理由原版 API 负责");
    }

    // =====================================================================================
    // 4. 背包已满
    // =====================================================================================

    @Test
    @DisplayName("背包已满：溢出掉落由原版 placeItemBackInInventory 处理，菜单不自行 drop")
    void inventoryFullDropsAtPlayer() throws Exception {
        String give = body(menu(), "private void giveToPlayer(");
        String normalized = give.replaceAll("\\s+", " ").trim();

        assertEquals("player.getInventory().placeItemBackInInventory(stack);", normalized,
                "背包已满时也必须把整栈交给原版 API；它会在找不到槽位时调用 player.drop 并结束");
        assertFalse(give.contains("if (!player.getInventory().add("),
                "背包插入与溢出掉落应集中委托给同一原版 API");
        assertFalse(give.contains("player.drop("),
                "菜单不得自己掉落；整栈 API 在无空间时会安全掉落剩余部分");
    }

    // =====================================================================================
    // 5. 整栈委托
    // =====================================================================================

    @Test
    @DisplayName("整栈委托：堆叠、溢出和槽位同步统一交给原版回收接口")
    void wholeStackDeliveryUsesVanillaInventoryRules() throws Exception {
        String menu = menu();
        String give = body(menu, "private void giveToPlayer(");
        String normalized = give.replaceAll("\\s+", " ").trim();

        assertEquals("player.getInventory().placeItemBackInInventory(stack);", normalized,
                "giveToPlayer 应整栈委托原版回收接口，统一使用其堆叠、溢出和同步规则");
        assertFalse(give.contains("getInventory().add("),
                "整栈交付通过原版回收接口处理");
        assertFalse(give.contains("player.drop("),
                "不得由菜单自己 drop；整栈 API 会在确实无空间时 drop 剩余部分");
        assertFalse(give.contains(".split("),
                "不得自行拆分栈；整栈循环由原版 API 负责");
        assertFalse(give.contains("getMaxStackSize("),
                "不得自行计算最大堆叠；整栈循环由原版 API 负责");
        assertFalse(menu.contains("if (!player.getInventory().add("),
                "菜单中不得残留 if (!Inventory.add(...)) 的旧回退");
    }

    // =====================================================================================
    // 6. 已安装模块不参与退还
    // =====================================================================================

    @Test
    @DisplayName("已安装模块不参与退还：installFromInput 成功后才 shrink，归还只碰 inputContainer")
    void installedModulesAreNotReturned() throws Exception {
        String install = body(menu(), "private void installFromInput(");
        int installOne = indexOf(install, "installOneModule(pending.copyWithCount(1))");
        int shrink = indexOf(install, "pending.shrink(1);");
        assertTrue(installOne < shrink, "只有 installOneModule 返回 true 后才从输入栈扣除");

        String returnBody = body(menu(), "private void returnPendingInput(");
        assertTrue(returnBody.contains("this.inputContainer.removeItemNoUpdate(INPUT_CONTAINER_SLOT)"),
                "归还来源必须是菜单自己的 inputContainer");
        assertFalse(returnBody.contains("this.workbench"),
                "归还不得触碰设备槽/已装模块列表");
        assertFalse(returnBody.contains("getModuleList"),
                "归还不得从已安装模块列表取物");
    }

    // =====================================================================================
    // 7. 唯一交付路径 + 防复制
    // =====================================================================================

    @Test
    @DisplayName("防复制：全类只有 giveToPlayer 一条交付路径，且不使用 clearContainer")
    void singleDeliveryPath() throws Exception {
        String menu = menu();
        assertEquals(1, count(menu, "void giveToPlayer("),
                "背包/掉落交付实现只能有一份");
        assertEquals(1, count(menu, "giveToPlayer(player, pending);"),
                "输入槽归还只能有一个调用点");
        assertEquals(1, count(menu, "placeItemBackInInventory(stack)"),
                "整栈交付 API 只能有一个调用点");
        assertEquals(1, count(menu, "removeItemNoUpdate(INPUT_CONTAINER_SLOT)"),
                "输入槽只能有一个清空出口；重复调用第二次看到空槽，才不会复制物品");
        assertFalse(menu.contains("clearContainer("),
                "不得使用 clearContainer：原版在玩家断线时会直接掉落全部内容，绕过“背包优先”语义");
    }
}
