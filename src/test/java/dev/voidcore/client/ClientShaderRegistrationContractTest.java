package dev.voidcore.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 客户端 shader 注册总线契约（纯源码检查，不启动客户端、不依赖真实 GL）。
 *
 * <p>NeoForge 21.1.249（FML 4.0.44）按监听器的事件类型分流总线：事件实现
 * {@code IModBusEvent} 时自动注册到 mod 总线，{@code RegisterShadersEvent} 即是如此；
 * 注解上的 {@code bus} 属性在该版本已废弃且被忽略。因此这里钉住的是
 * 「ClientSetup.onRegisterShaders 是唯一入口、斩击渲染器不再保留注解订阅」这一单一注册契约，
 * 而不是已废弃的 bus 属性。</p>
 */
class ClientShaderRegistrationContractTest {
    private static final Path JAVA = Path.of("src/main/java/dev/voidcore");

    @Test
    void clientSetupKeepsTheShaderListenerAndRegistersEveryShaderOnce() throws IOException {
        String setup = code("client/ClientSetup.java");

        assertTrue(setup.contains("@EventBusSubscriber(modid = VoidCore.MODID,"),
                "ClientSetup 必须保留 mod 订阅入口");
        assertTrue(setup.contains("value = Dist.CLIENT)"),
                "shader 注册只能发生在客户端");
        assertTrue(setup.contains("@SubscribeEvent\n    public static void onRegisterShaders(RegisterShadersEvent event)"),
                "onRegisterShaders 必须是 @SubscribeEvent 监听方法，FML 才能把实现 IModBusEvent 的事件派发到 mod 总线");
        assertEquals(1, occurrences(setup, "VoidSlashRenderer.register(event);"),
                "斩击 shader 必须且只能在 ClientSetup.onRegisterShaders 中显式注册一次");
        assertEquals(1, occurrences(setup, "VoidPortalSurface.registerShader(event);"),
                "传送门 shader 的既有注册入口不能改变");
        assertEquals(1, occurrences(setup, "VoidSpaceRimRenderer.registerShader(event);"),
                "边缘 shader 的既有注册入口不能改变");
    }

    @Test
    void slashRendererUsesExplicitRegistrationWithoutAnnotationSubscription() throws IOException {
        String renderer = code("wand/VoidSlashRenderer.java");

        assertFalse(renderer.contains("@EventBusSubscriber"),
                "斩击渲染器不能保留 @EventBusSubscriber 自动订阅，否则会与 ClientSetup 显式注册重复");
        assertFalse(renderer.contains("@SubscribeEvent"),
                "register 不能保留 @SubscribeEvent，否则事件触发时会再次注册同一 shader");
        assertTrue(renderer.contains("public static void register(RegisterShadersEvent event) throws IOException"),
                "显式注册入口必须是 ClientSetup 可调用的 public static 方法");
        assertTrue(renderer.contains("VoidCore.id(\"void_slash\")")
                        && renderer.contains("DefaultVertexFormat.POSITION_TEX_COLOR"),
                "显式注册仍指向原 shader 资源路径与顶点格式");
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        for (int index = text.indexOf(needle); index >= 0; index = text.indexOf(needle, index + needle.length())) {
            count++;
        }
        return count;
    }

    private static String code(String relative) throws IOException {
        return Files.readString(JAVA.resolve(relative))
                .replace("\r\n", "\n")
                .replaceAll("(?s)/\\*.*?\\*/|(?m)//[^\\r\\n]*", "");
    }
}
