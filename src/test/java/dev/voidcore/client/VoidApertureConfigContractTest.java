package dev.voidcore.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * item78 配置表面契约：CLIENT 键、真实渲染读者与双语说明。
 *
 * <p>test 源集零 Minecraft / NeoForge 依赖，不能实例化 {@code ModConfigSpec}；
 * 因此这里沿用项目既有的源码契约检查方式（见 {@code MatterPortResourceContractTest}），
 * 锁住「键存在、默认 true、注册为 CLIENT、渲染器逐帧读取、中英文都有说明」。</p>
 */
@DisplayName("visual.voidApertureAnimation 配置契约")
class VoidApertureConfigContractTest {

    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");
    private static final Path LANG = Path.of("src", "main", "resources", "assets", "voidcore", "lang");

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("CLIENT 规格：visual.voidApertureAnimation 默认 true，并注册为 CLIENT")
    void clientSpecHasAuthorizedDefaultAndRegistration() throws IOException {
        String spec = read(JAVA.resolve("VoidCoreClientConfig.java"));
        assertTrue(spec.contains(".push(\"visual\")"), "配置必须位于 visual 节");
        assertTrue(spec.contains(".define(\"voidApertureAnimation\", true)"),
                "默认值必须是产品授权的 true");
        assertTrue(spec.contains("voidcore-client.toml"),
                "注释必须写明保存位置 config/voidcore-client.toml");

        String main = read(JAVA.resolve("VoidCore.java"));
        assertEquals(1, countOccurrences(main, "registerConfig(ModConfig.Type.CLIENT, VoidCoreClientConfig.SPEC)"),
                "CLIENT Spec 必须注册一次；缺少注册等于键永远不生效");
        assertEquals(1, countOccurrences(main, "registerConfig(ModConfig.Type.SERVER, VoidCoreServerConfig.SPEC)"),
                "SERVER Spec 必须注册一次，承接 item79 的有效服务端配置");
        assertEquals(0, countOccurrences(main, "registerConfig(ModConfig.Type.COMMON,"),
                "旧 COMMON 注册已随 item79 退役：当前注册合同为 SERVER/CLIENT 各一次、COMMON 为零");
    }

    private static int countOccurrences(String source, String literal) {
        int count = 0;
        int index = 0;
        while ((index = source.indexOf(literal, index)) >= 0) {
            count++;
            index += literal.length();
        }
        return count;
    }

    @Test
    @DisplayName("孔径渲染器逐帧读取本地开关，并走动态/静态帧选择")
    void rendererReadsTheSwitchEveryFrame() throws IOException {
        String renderer = read(JAVA.resolve("client/VoidApertureRenderer.java"));
        assertTrue(renderer.contains("boolean animation = VoidCoreClientConfig.voidApertureAnimation();"),
                "VoidApertureRenderer 必须在每个渲染帧读取 visual.voidApertureAnimation");
        assertTrue(renderer.contains("VoidApertureGeometry.frameFor(animation, ticks, phase)"),
                "渲染器必须把逐帧开关传给 frameFor 选择动态或静态帧");

        String geometry = read(JAVA.resolve("client/VoidApertureGeometry.java"));
        assertTrue(geometry.contains("static Frame staticFrame(float phase)"),
                "静态帧入口必须存在");
        assertTrue(geometry.contains("if (animation && near && frame.opened() > 0.95F)"),
                "静态模式必须在绘图层跳过内落束");
    }

    @Test
    @DisplayName("中英文语言文件均提供设置页名称与说明")
    void bothLanguagesDescribeTheSetting() throws IOException {
        for (String locale : List.of("en_us.json", "zh_cn.json")) {
            String lang = read(LANG.resolve(locale));
            for (String key : List.of(
                    "voidcore.configuration.visual",
                    "voidcore.configuration.voidApertureAnimation",
                    "voidcore.configuration.voidApertureAnimation.tooltip")) {
                assertTrue(lang.contains("\"" + key + "\""),
                        locale + " 缺少配置语言键 " + key);
            }
        }
    }

    @Test
    @DisplayName("TOML 注释同时提供中文与英文说明")
    void tomlCommentsAreBilingual() throws IOException {
        String spec = read(JAVA.resolve("VoidCoreClientConfig.java"));
        assertTrue(spec.contains("多方块孔径动画：控制"), "配置注释必须包含中文说明");
        assertTrue(spec.contains("Multiblock aperture animation"), "配置注释必须包含英文说明");
        assertTrue(spec.contains("静态壳体"), "注释必须说明关闭后的静态壳体");
        assertTrue(spec.contains("infall beam"), "注释必须说明关闭内落束");
    }
}
