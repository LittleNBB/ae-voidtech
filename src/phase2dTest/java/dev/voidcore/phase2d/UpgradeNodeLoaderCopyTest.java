package dev.voidcore.phase2d;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.util.List;

import dev.voidcore.logic.CostSpec;
import dev.voidcore.modifier.NodeEffect;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeNodeLoader;
import dev.voidcore.upgrade.UpgradeTreeValidator;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeNodeLoaderCopyTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"throughput", "througput"})
    void sourceCopyPreservesEveryOtherRecordComponent(String categoryRaw) throws Exception {
        UpgradeNode original = node(categoryRaw);
        for (String packId : List.of("mod_resources", "mod_data", "mod/voidcore",
                "mod/voidcore,other", "mod/other", "vanilla", "file/testpack", "example")) {
            UpgradeNode copy = withSource(original, packId);

            String expectedSource = switch (packId) {
                case "mod_resources", "mod_data", "mod/voidcore", "mod/voidcore,other",
                     "vanilla" -> "builtin";
                default -> "datapack:" + packId;
            };
            assertEquals(expectedSource, copy.source(), packId);
            for (RecordComponent component : UpgradeNode.class.getRecordComponents()) {
                if (!component.getName().equals("source")) {
                    assertEquals(component.getAccessor().invoke(original),
                            component.getAccessor().invoke(copy), component.getName());
                }
            }
            assertEquals("datapack:original", original.source());
            assertEquals(categoryRaw, original.categoryRaw());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"mod_resources", "mod_data", "mod/voidcore", "example"})
    void invalidCategoryKeepsItsDiagnosticAndQuarantine(String packId) throws Exception {
        UpgradeNode root = new UpgradeNode("root", 0, UpgradeNode.Kind.ROOT,
                UpgradeNode.Role.ROOT, UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                true, null, null, "root", "builtin", List.of(), "throughput");
        UpgradeNode original = new UpgradeNode("bad", 1, UpgradeNode.Kind.SYSTEM,
                UpgradeNode.Role.BRANCH, UpgradeNode.Pacing.MINOR_UNLOCK,
                List.of("root"), List.of(), List.of(), List.of(), List.of(),
                true, 1, null, "bad category", "datapack:original", List.of(), "througput");
        UpgradeTreeValidator.Result before = UpgradeTreeValidator.validate(List.of(root, original));
        UpgradeNode copy = withSource(original, packId);
        UpgradeTreeValidator.Result after = UpgradeTreeValidator.validate(List.of(root, copy));

        assertEquals("througput", copy.categoryRaw());
        assertFalse(before.ok());
        assertTrue(before.errors().stream().anyMatch(issue ->
                issue.code().equals("CATEGORY_INVALID") && issue.message().contains("througput")));
        assertTrue(before.quarantine().containsKey("bad"));
        assertEquals(before.errors(), after.errors());
        assertEquals(before.warnings(), after.warnings());
        assertEquals(before.quarantine(), after.quarantine());
        assertEquals(before.reachable(), after.reachable());
    }

    private static UpgradeNode node(String categoryRaw) {
        return new UpgradeNode("copy", 7, UpgradeNode.Kind.RULE, UpgradeNode.Role.JUNCTION,
                UpgradeNode.Pacing.MILESTONE, List.of("all"), List.of("any"),
                List.of(new UpgradeNode.PrereqGroup(List.of("group-a", "group-b"), 1)),
                List.of("excluded"), List.of(CostSpec.ofItem("minecraft:flint", 3)),
                false, 3, "entry", "copy metadata", "datapack:original",
                List.of(new NodeEffect("voidcore:throughput.base", "add", 2)), categoryRaw);
    }

    private static UpgradeNode withSource(UpgradeNode node, String packId) throws Exception {
        PackResources pack = (PackResources) Proxy.newProxyInstance(
                PackResources.class.getClassLoader(), new Class<?>[]{PackResources.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("packId")) {
                        return packId;
                    }
                    throw new AssertionError("Unexpected pack operation: " + method.getName());
                });
        Resource resource = new Resource(pack, InputStream::nullInputStream);
        Method method = UpgradeNodeLoader.class.getDeclaredMethod("withSource", UpgradeNode.class, Resource.class);
        method.setAccessible(true);
        return (UpgradeNode) method.invoke(null, node, resource);
    }
}
