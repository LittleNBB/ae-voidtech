package dev.voidcore.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code VoidPortalRenderer} 客户端离屏资源生命周期的<b>源码契约</b>（纯 JDK + JUnit，不碰 Minecraft/GL）。
 *
 * <p>test 源集零 Minecraft 依赖（见 build.gradle），且 TextureTarget 的真实创建/销毁必须有 GL 上下文，
 * 所以这里不伪造 GL，而是钉住资源归属、清理入口和“先摘引用再释放/重建”的结构约束。
 * 真实客户端内登出、换维度、资源包重载后的显存与画面验收仍是 Deferred。</p>
 */
class VoidPortalLifecycleContractTest {

    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static String code(String relative) throws Exception {
        String source = Files.readString(JAVA.resolve(relative), StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        return source.replaceAll("(?s)/\\*.*?\\*/|(?m)//[^\\r\\n]*", "");
    }

    private static String renderer() throws Exception {
        return code("client/VoidPortalRenderer.java");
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

    @Test
    @DisplayName("只有渲染器持有并创建两张离屏 target，且 destroyBuffers 只有空安全的单一出口")
    void singleOwnerAndSingleDestroyExit() throws Exception {
        String renderer = renderer();
        assertTrue(renderer.contains("private static TextureTarget targetA;"));
        assertTrue(renderer.contains("private static TextureTarget targetB;"));
        assertEquals(1, count(renderer, "new TextureTarget("),
                "离屏 target 只能在一个地方创建，避免绕过清理/归属跟踪的第二个创建路径");
        assertTrue(body(renderer, "private static TextureTarget prepareTarget(").contains("new TextureTarget("),
                "唯一的创建点必须在 prepareTarget 内");
        assertEquals(1, count(renderer, ".destroyBuffers()"),
                "销毁只能走 destroyTarget，其他路径不得直接释放以免重复释放或绕过摘引用");
        String destroy = body(renderer, "private static void destroyTarget(");
        assertTrue(destroy.contains("if (target != null)"));
        assertTrue(destroy.contains("target.destroyBuffers();"));
        assertTrue(indexOf(destroy, "if (target != null)") < indexOf(destroy, "target.destroyBuffers()"),
                "未初始化/已清理的 null target 必须先判空");
        assertFalse(code("client/ClientSetup.java").contains("new TextureTarget("),
                "ClientSetup 只负责注册重载监听，不应另建离屏资源");
    }

    @Test
    @DisplayName("登出与新登录都会复位会话状态，渲染器仍订阅游戏总线")
    void sessionBoundariesResetState() throws Exception {
        String renderer = renderer();
        String annotation = renderer.substring(indexOf(renderer, "@EventBusSubscriber"),
                indexOf(renderer, "public final class VoidPortalRenderer"));
        assertTrue(annotation.contains("modid = VoidCore.MODID"));
        assertTrue(annotation.contains("value = Dist.CLIENT"));
        assertFalse(annotation.contains("bus ="), "登出/登录/世界卸载是游戏总线事件，不能挂到 MOD 总线");
        for (String event : new String[] {
                "public static void onLogout(",
                "public static void onLoggingIn(",
                "public static void onLevelUnload("}) {
            int method = indexOf(renderer, event);
            int annotationStart = renderer.lastIndexOf("@SubscribeEvent", method);
            assertTrue(annotationStart >= 0 && method - annotationStart < 80,
                    "事件处理器必须带 @SubscribeEvent：" + event);
        }
        String logout = body(renderer, "public static void onLogout(");
        assertTrue(logout.contains("resetClientState();"), "登出必须回收资源并复位诊断状态");
        String login = body(renderer, "public static void onLoggingIn(");
        assertTrue(login.contains("resetClientState();"), "新登录必须兜底清理旧会话状态");
    }

    @Test
    @DisplayName("世界卸载只清理属于当前客户端世界对象的资源")
    void levelUnloadMatchesClientLevelIdentity() throws Exception {
        String unload = body(renderer(), "public static void onLevelUnload(");
        assertTrue(unload.contains("event.getLevel() instanceof ClientLevel level && level == targetLevel"),
                "必须按 ClientLevel 身份匹配，集成服务器的 ServerLevel 卸载不得误清当前门面资源");
        assertTrue(unload.contains("resetClientState();"));
        assertFalse(unload.contains(".equals("), "世界归属用对象身份比较，而不是值相等");
    }

    @Test
    @DisplayName("客户端资源重载监听已注册，并走同一清理入口")
    void resourceReloadIsRegisteredAndCleansTargets() throws Exception {
        String setup = code("client/ClientSetup.java");
        assertTrue(setup.contains("bus = EventBusSubscriber.Bus.MOD"),
                "RegisterClientReloadListenersEvent 是 mod 总线事件，注册入口不能挂错总线");
        assertTrue(setup.contains("event.registerReloadListener((ResourceManagerReloadListener) VoidPortalRenderer::onResourceReload);"),
                "资源包重载/重建必须通知渲染器释放旧资源");
        String reload = body(renderer(), "static void onResourceReload(");
        assertTrue(reload.contains("resetClientState();"));
    }

    @Test
    @DisplayName("每帧进入渲染前先同步客户端世界；世界变化先清理再绑定新世界")
    void worldChangeIsObservedBeforeAnyRenderEarlyReturn() throws Exception {
        String renderer = renderer();
        String stage = body(renderer, "public static void onRenderStage(");
        int guardReturn = indexOf(stage, "if (rendering)");
        int sync = indexOf(stage, "syncClientWorld();");
        int clear = indexOf(stage, "PortalStencil.clear();");
        int tryStart = indexOf(stage, "try {");
        assertTrue(guardReturn < tryStart && tryStart < sync && sync < clear,
                "同步世界必须在重入守卫之后、模板清理与所有门判定/提前返回之前执行");
        String syncBody = body(renderer, "private static void syncClientWorld(");
        int mismatch = indexOf(syncBody, "if (minecraft.level != targetLevel)");
        int reset = indexOf(syncBody, "resetClientState();");
        int bind = indexOf(syncBody, "targetLevel = minecraft.level;");
        assertTrue(mismatch < reset && reset < bind,
                "发现世界对象变化时必须先释放旧资源/复位诊断，再把归属绑定到新世界");
    }

    @Test
    @DisplayName("统一复位会清空世界归属、failureLogged 与两张 target 引用后再释放")
    void resetClearsOwnershipDiagnosticsAndReferencesBeforeRelease() throws Exception {
        String renderer = renderer();
        String reset = body(renderer, "private static void resetClientState(");
        int level = indexOf(reset, "targetLevel = null;");
        int failure = indexOf(reset, "failureLogged = false;");
        int release = indexOf(reset, "releaseTargets();");
        assertTrue(level < release && failure < release,
                "先复位世界归属与诊断开关，再释放资源，确保新会话/新世界诊断不会被旧 failureLogged 抑制");
        String releaseBody = body(renderer, "private static void releaseTargets(");
        int clearA = indexOf(releaseBody, "targetA = null;");
        int clearB = indexOf(releaseBody, "targetB = null;");
        int destroyA = indexOf(releaseBody, "destroyTarget(a);");
        int destroyB = indexOf(releaseBody, "destroyTarget(b);");
        assertTrue(clearA < destroyA && clearB < destroyB,
                "必须先摘空字段再销毁，重复清理或重入时才不会再次拿到同一对象");
        assertTrue(releaseBody.contains("try {") && releaseBody.contains("} finally {"),
                "一端销毁异常时仍必须尝试释放另一端");
    }

    @Test
    @DisplayName("prepareTarget 仅在非空且尺寸相同时复用；销毁/重建失败不会留下已销毁引用")
    void prepareTargetReusesOnlyLiveSameSizeAndNeverStoresDestroyedTarget() throws Exception {
        String prepare = body(renderer(), "private static TextureTarget prepareTarget(");
        int reuse = indexOf(prepare, "if (current != null && current.width == width && current.height == height)");
        int reuseReturn = indexOf(prepare, "return current;");
        int destroyA = indexOf(prepare, "destroyTarget(stale);");
        int create = indexOf(prepare, "TextureTarget replacement = new TextureTarget(width, height, true, Minecraft.ON_OSX);");
        assertTrue(reuse < reuseReturn && reuseReturn < destroyA && destroyA < create,
                "同尺寸复用必须早于销毁与新建；未初始化或尺寸变化则重建");
        assertFalse(prepare.contains("current.destroyBuffers()"),
                "不能直接销毁仍被字段引用的旧对象，必须先摘空字段");
        int branchAStart = indexOf(prepare.substring(reuseReturn), "if (forA) {") + reuseReturn;
        int branchBStart = indexOf(prepare, "} else {");
        int branchBEnd = indexOf(prepare, "TextureTarget replacement = new TextureTarget");
        String branchA = prepare.substring(branchAStart, branchBStart);
        String branchB = prepare.substring(branchBStart, branchBEnd);
        assertTrue(indexOf(branchA, "targetA = null;") < indexOf(branchA, "destroyTarget(stale);"),
                "A 槽必须先摘引用再销毁");
        assertTrue(indexOf(branchB, "targetB = null;") < indexOf(branchB, "destroyTarget(stale);"),
                "B 槽必须先摘引用再销毁");
        assertTrue(indexOf(prepare, "targetA = replacement;") > create);
        assertTrue(indexOf(prepare, "targetB = replacement;") > create);
        assertFalse(branchA.contains("= replacement;") || branchB.contains("= replacement;"),
                "成功创建前不得把 replacement 写回字段");
    }

    @Test
    @DisplayName("清理后再次渲染按需重建，失败时门面回退到纹理 0 而不解引用空 target")
    void renderAfterCleanupRebuildsOrFallsBackWithoutNullDereference() throws Exception {
        String renderer = renderer();
        String counterpart = body(renderer, "private static boolean renderCounterpartSafely(");
        assertTrue(counterpart.contains("TextureTarget target = prepareTarget(forA, width, height);"),
                "清理后重新进入离屏渲染必须由 prepareTarget 按需重建");
        int prepareCall = indexOf(counterpart, "prepareTarget(forA, width, height)");
        int renderCall = indexOf(counterpart, "renderCounterpartScene(minecraft, target, from, to, eye, projection);");
        assertTrue(prepareCall < renderCall);
        assertTrue(counterpart.contains("return false;"),
                "一端准备/渲染失败只让该端回退，不向上抛出拖垮整个渲染阶段");
        String scene = body(renderer, "private static void renderPortalScene(");
        assertTrue(scene.contains("readyA ? targetA.getColorTextureId() : 0"),
                "A 端未就绪（含清理后尚未成功重建）必须回退到纹理 0");
        assertTrue(scene.contains("readyB ? targetB.getColorTextureId() : 0"),
                "B 端未就绪（含清理后尚未成功重建）必须回退到纹理 0");
        String stage = body(renderer, "public static void onRenderStage(");
        assertTrue(stage.contains("logFailureOnce(throwable);"));
        String log = body(renderer, "private static void logFailureOnce(");
        assertTrue(log.contains("if (failureLogged)") && log.contains("failureLogged = true;"));
    }
}
