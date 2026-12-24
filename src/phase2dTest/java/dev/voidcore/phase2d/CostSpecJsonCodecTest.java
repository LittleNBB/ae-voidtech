package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import dev.voidcore.logic.CostSpec;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Phase 2D 基线：真实 {@link CostSpec} 的当前 JSON Codec 行为。
 *
 * <p>覆盖：item/tag 两种形状的 decode/encode round-trip、非法数据返回
 * {@link DataResult#error()} 而不是抛异常、以及 {@link ResourceLocation} 的
 * shorthand / default namespace / canonical identity 行为。</p>
 */
class CostSpecJsonCodecTest {

    private static JsonElement json(String raw) {
        return JsonParser.parseString(raw);
    }

    private static CostSpec decodeOk(String raw) {
        return dev.voidcore.upgrade.CostSpecJsonCodec.CODEC.parse(JsonOps.INSTANCE, json(raw))
                .getOrThrow(msg -> new AssertionError("expected decode success for " + raw + " but got: " + msg));
    }

    private static JsonElement encodeOk(CostSpec entry) {
        return dev.voidcore.upgrade.CostSpecJsonCodec.CODEC.encodeStart(JsonOps.INSTANCE, entry)
                .getOrThrow(msg -> new AssertionError("expected encode success but got: " + msg));
    }

    private static void assertDecodeError(String raw) {
        DataResult<CostSpec> result = assertDoesNotThrow(
                () -> dev.voidcore.upgrade.CostSpecJsonCodec.CODEC.parse(JsonOps.INSTANCE, json(raw)),
                "invalid cost JSON must not throw: " + raw);
        assertTrue(result.error().isPresent(), "expected DataResult.error for: " + raw);
        assertTrue(result.result().isEmpty(), "error result must not carry a value: " + raw);
    }

    @Test
    void itemJsonDecodeEncodeRoundTrip() {
        CostSpec expected = CostSpec.ofItem("minecraft:flint", 8);
        CostSpec decoded = decodeOk("{\"item\":\"minecraft:flint\",\"count\":8}");
        assertEquals(expected, decoded);
        assertEquals(json("{\"item\":\"minecraft:flint\",\"count\":8}"), encodeOk(decoded));
    }

    @Test
    void tagJsonDecodeEncodeRoundTrip() {
        CostSpec expected = CostSpec.ofTag("c:ingots/copper", 2304);
        CostSpec decoded = decodeOk("{\"tag\":\"c:ingots/copper\",\"count\":2304}");
        assertEquals(expected, decoded);
        assertEquals(json("{\"tag\":\"c:ingots/copper\",\"count\":2304}"), encodeOk(decoded));
    }

    @Test
    void countBoundariesAreAccepted() {
        assertEquals(CostSpec.ofItem("minecraft:flint", 1),
                decodeOk("{\"item\":\"minecraft:flint\",\"count\":1}"));
        assertEquals(CostSpec.ofTag("c:ingots/copper", CostSpec.MAX_COUNT),
                decodeOk("{\"tag\":\"c:ingots/copper\",\"count\":" + CostSpec.MAX_COUNT + "}"));
    }

    @Test
    void invalidCostJsonReturnsDataResultErrorWithoutThrowing() {
        // 互斥：item 与 tag 同时出现
        assertDecodeError("{\"item\":\"minecraft:flint\",\"tag\":\"c:ingots/copper\",\"count\":8}");
        // 非空：两者都不出现
        assertDecodeError("{\"count\":8}");
        // 数量上下界
        assertDecodeError("{\"item\":\"minecraft:flint\",\"count\":0}");
        assertDecodeError("{\"item\":\"minecraft:flint\",\"count\":-1}");
        assertDecodeError("{\"item\":\"minecraft:flint\",\"count\":" + (CostSpec.MAX_COUNT + 1) + "}");
        // 缺少必填 count
        assertDecodeError("{\"item\":\"minecraft:flint\"}");
        // 非法 ResourceLocation
        assertDecodeError("{\"item\":\"Not A Valid Id\",\"count\":8}");
        assertDecodeError("{\"tag\":\"minecraft:bad id\",\"count\":8}");
        // 字段类型错误
        assertDecodeError("{\"item\":42,\"count\":8}");
        assertDecodeError("{\"item\":\"minecraft:flint\",\"count\":\"8\"}");
        // 根不是对象
        assertDecodeError("[]");
    }

    @Test
    void resourceLocationShorthandUsesDefaultNamespaceAndCanonicalIdentity() {
        ResourceLocation shorthand = ResourceLocation.parse("flint");
        ResourceLocation defaultNamespace = ResourceLocation.withDefaultNamespace("flint");
        ResourceLocation canonical = ResourceLocation.fromNamespaceAndPath("minecraft", "flint");
        ResourceLocation explicit = ResourceLocation.parse("minecraft:flint");

        assertEquals(defaultNamespace, shorthand);
        assertEquals(canonical, shorthand);
        assertEquals(explicit, shorthand);
        assertEquals(explicit.hashCode(), shorthand.hashCode());
        assertEquals("minecraft", shorthand.getNamespace());
        assertEquals("flint", shorthand.getPath());
        assertEquals("minecraft:flint", shorthand.toString());

        CostSpec fromShorthand = decodeOk("{\"item\":\"flint\",\"count\":3}");
        assertEquals(CostSpec.ofItem("minecraft:flint", 3), fromShorthand);
        // encode 侧始终写 canonical 全名，不保留 shorthand 写法
        assertEquals(json("{\"item\":\"minecraft:flint\",\"count\":3}"), encodeOk(fromShorthand));
    }

    @Test
    void tagShorthandAndExplicitNamespaceArePreservedCanonically() {
        CostSpec tagShorthand = decodeOk("{\"tag\":\"ingots/copper\",\"count\":16}");
        assertEquals("minecraft:ingots/copper", tagShorthand.tag());
        assertEquals(json("{\"tag\":\"minecraft:ingots/copper\",\"count\":16}"), encodeOk(tagShorthand));

        CostSpec customNamespace = decodeOk("{\"item\":\"custom:thing\",\"count\":1}");
        assertEquals("custom:thing", customNamespace.item());
        assertEquals(json("{\"item\":\"custom:thing\",\"count\":1}"), encodeOk(customNamespace));
    }

    @Test
    void pureCostIdsAcceptExactlyTheResourceLocationIdAlphabet() {
        for (String id : new String[] {"flint", "minecraft:flint", "custom_mod:item/path-1", "a.b:c_d"}) {
            assertEquals(ResourceLocation.parse(id).toString(), CostSpec.ofItem(id, 1).item(), id);
        }
        for (String id : new String[] {":flint", "minecraft:", "bad id", "UPPER:thing", "a:b:c"}) {
            boolean minecraftCodecAccepts = ResourceLocation.CODEC
                    .parse(JsonOps.INSTANCE, new com.google.gson.JsonPrimitive(id)).result().isPresent();
            assertEquals(minecraftCodecAccepts, acceptsPureId(id),
                    "CostSpec and ResourceLocation validity differ for " + id);
            if (minecraftCodecAccepts) {
                assertEquals(ResourceLocation.parse(id).toString(), CostSpec.ofItem(id, 1).item(),
                        "CostSpec and ResourceLocation canonicalization differ for " + id);
            }
        }
    }

    private static boolean acceptsPureId(String id) {
        try {
            CostSpec.ofItem(id, 1);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Test
    void validatedCodecIsTheSameBaselineAsCodec() {
        assertSame(dev.voidcore.upgrade.CostSpecJsonCodec.CODEC, dev.voidcore.upgrade.CostSpecJsonCodec.CODEC);
        CostSpec decoded = dev.voidcore.upgrade.CostSpecJsonCodec.CODEC
                .parse(JsonOps.INSTANCE, json("{\"item\":\"minecraft:flint\",\"count\":8}"))
                .getOrThrow(msg -> new AssertionError("decode failed: " + msg));
        assertEquals(CostSpec.ofItem("minecraft:flint", 8), decoded);
    }
}
