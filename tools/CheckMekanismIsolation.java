package dev.voidcore;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 构建期临时校验（M2-001-C2）：扫描产出的 .class 常量池，确认除
 * {@code dev/voidcore/compat/mekanism/} 包外**没有任何类引用 mekanism.***。
 *
 * <p>为什么不只 grep 源码：{@code import} 只是源码层线索，真正决定运行期类加载的是
 * 常量池里的 {@code CONSTANT_Class} / {@code CONSTANT_NameAndType} 条目。
 * 例如把 Mekanism 类型写在方法签名、字段类型或泛型里，即便没有 import 也会泄漏 ——
 * 没装 Mekanism 时那个类一被加载就 {@code NoClassDefFoundError}。
 * 本校验直接读字节码，正是为了堵这条最危险的路径。</p>
 *
 * <p>用法：只在本轮验证时手工跑一次，不进入正式构建。
 * 跑法见交付说明（用 JDK 21 的 java 以单文件源码模式执行）。</p>
 */
public final class CheckMekanismIsolation {

    private static final String FORBIDDEN_PREFIX = "mekanism.";
    private static final String FORBIDDEN_PATH = "mekanism/";
    private static final String ALLOWED_PACKAGE = "dev/voidcore/compat/mekanism";

    /**
     * 真正要堵的是**外部 Mekanism 包的引用**（{@code mekanism/api/...}、{@code mekanism/api.Action}、
     * {@code (Lmekanism/api/chemical/ChemicalStack;)} 这类描述符）。
     *
     * <p>我们自己兼容包的类名（{@code dev/voidcore/compat/mekanism/MekanismCompat}）与
     * 局部变量名（{@code hasMekanism}）也会命中「含 mekanism」这种粗暴匹配 —— 那正是
     * 本方法改成前缀判定的原因，否则校验会把自己的门面当成违规。</p>
     */
    private static boolean isForbiddenReference(String ref) {
        String lower = ref.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith(FORBIDDEN_PREFIX) || lower.startsWith("l" + FORBIDDEN_PATH)) {
            return true;                                 // mekanism.xxx / Lmekanism/xxx;
        }
        // 描述符内部的引用，例如 (Lmekanism/api/Action;)V 或 Lnet/...;Lmekanism/...;
        return lower.contains(FORBIDDEN_PATH) && !lower.contains(ALLOWED_PACKAGE);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args.length > 0 ? args[0] : "build/classes/java/main");
        List<String> violations = new ArrayList<>();
        int scanned = 0;

        try (Stream<Path> files = Files.walk(root)) {
            List<Path> classFiles = files
                    .filter(p -> p.toString().endsWith(".class"))
                    .toList();
            for (Path classFile : classFiles) {
                String rel = root.relativize(classFile).toString().replace('\\', '/');
                String className = rel.substring(0, rel.length() - ".class".length());
                if (className.startsWith(ALLOWED_PACKAGE)) {
                    continue;   // 兼容包允许引用 Mekanism
                }
                scanned++;
                for (String ref : classReferences(classFile)) {
                    if (isForbiddenReference(ref)) {
                        violations.add(className + "  ->  " + ref);
                    }
                }
            }
        }

        System.out.println("ISOLATION scanned=" + scanned + " violations=" + violations.size());
        for (String v : violations) {
            System.out.println("ISOLATION VIOLATION: " + v);
        }
        if (violations.isEmpty()) {
            System.out.println("ISOLATION OK: no mekanism reference outside compat/mekanism");
        } else {
            System.exit(1);
        }
    }

    /** 读出常量池里所有 UTF-8 字符串（类名/方法名/描述符都在其中）。 */
    private static List<String> classReferences(Path file) throws Exception {
        List<String> out = new ArrayList<>();
        try (InputStream in = new FileInputStream(file.toFile());
             DataInputStream data = new DataInputStream(new java.io.BufferedInputStream(in))) {
            if (data.readInt() != 0xCAFEBABE) {
                return out;
            }
            data.readUnsignedShort();   // minor
            data.readUnsignedShort();   // major
            int cpCount = data.readUnsignedShort();
            for (int i = 1; i < cpCount; i++) {
                int tag = data.readUnsignedByte();
                switch (tag) {
                    case 1 -> out.add(data.readUTF());          // CONSTANT_Utf8
                    case 7, 8, 16, 19, 20 -> data.skipBytes(2); // Class/String/MethodType/Module/Package
                    case 15 -> data.skipBytes(3);               // MethodHandle
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> data.skipBytes(4);
                    case 5, 6 -> {                              // Long/Double 占两个槽
                        data.skipBytes(8);
                        i++;
                    }
                    default -> throw new IllegalStateException("unknown cp tag " + tag + " in " + file);
                }
            }
        }
        return out;
    }
}
