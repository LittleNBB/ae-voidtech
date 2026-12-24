package dev.voidcore.client;

/** Geometry in block units, shared by the dark aperture and its animated rim. */
final class VoidApertureGeometry {

    static final float EFFECT_REACH = 5.4F;
    static final int SHADOW = 0xff05030b;

    private static final float OPEN_RADIUS = 4.55F;
    private static final double TAU = Math.PI * 2.0;
    private static final double OPEN_TICKS = 34.0;
    private static final Shell NEAR = makeShell(36, 20);
    private static final Shell FAR = makeShell(22, 12);

    // Interrupted arcs around the same opening, with separate taper and color.
    private static final Cut[] RIM = {
            new Cut(0.35, 0.63, 0.96F, 0xb5abff),
            new Cut(1.11, 0.47, 0.72F, 0x9fc1ff),
            new Cut(2.78, 0.37, 0.56F, 0x9a8bdf),
            new Cut(4.01, 0.92, 0.87F, 0xaea5ff)
    };

    private VoidApertureGeometry() {
    }

    @FunctionalInterface
    interface Vertex {
        void put(float x, float y, float z, int argb);
    }

    record Frame(double seconds, double drift, float radius, float opened, float ignition) {
    }

    private record Cut(double start, double span, float intensity, int rgb) {
    }

    private record Shell(float[] xyz, int[] triangles) {
    }

    private record View(double nx, double ny, double nz, double rx, double rz,
                        double ux, double uy, double uz) {
        static View from(double x, double y, double z, double distance) {
            double nx = x / distance;
            double ny = y / distance;
            double nz = z / distance;
            double horizontal = Math.hypot(nx, nz);
            double rx = horizontal < 1e-6 ? 1.0 : nz / horizontal;
            double rz = horizontal < 1e-6 ? 0.0 : -nx / horizontal;
            return new View(nx, ny, nz, rx, rz, ny * rz, nz * rx - nx * rz, -ny * rx);
        }

        void point(Vertex out, double angle, double radius, double depth, int argb) {
            double x = Math.cos(angle) * radius;
            double y = Math.sin(angle) * radius;
            out.put((float) (rx * x + ux * y + nx * depth), (float) (uy * y + ny * depth),
                    (float) (rz * x + uz * y + nz * depth), argb);
        }
    }

    private record Stroke(double angle, double radius, float weight, float width) {
    }

    static Frame frame(double ticks, float phase) {
        double seconds = Math.max(0.0, ticks) / 20.0;
        float opened = ease((ticks - 5.0) / (OPEN_TICKS - 5.0));
        float ignition = ease(ticks / 6.0);
        float radius = opened * (OPEN_RADIUS + (float) Math.sin(seconds * 0.84 + phase * TAU) * 0.045F);
        double drift = phase * 0.5 + 0.17 * Math.sin(seconds * 0.35 + phase)
                + 0.09 * Math.sin(seconds * 0.71);
        return new Frame(seconds, drift, radius, opened, ignition);
    }

    /**
     * 静态帧：本地关闭孔径动画时使用。球体按「完全展开」呈现，壳与边缘的几何和透明度
     * 不随时间推进；{@code drift} 只保留按核心位置固定的相位。
     */
    static Frame staticFrame(float phase) {
        return new Frame(0.0D, phase * 0.5D, OPEN_RADIUS, 1.0F, 1.0F);
    }

    /**
     * 按本地动画开关选择帧来源。
     *
     * <p>动态模式仍按服务端同步的 {@code openedAt} 计算 ticks 推进；静态模式忽略 ticks，
     * 所以关闭期间新形成的球体立即显示完全展开的静态孔径，再次开启时又按实际形成时间
     * 恢复对应阶段。</p>
     */
    static Frame frameFor(boolean animation, double ticks, float phase) {
        return animation ? frame(ticks, phase) : staticFrame(phase);
    }

    static void shadow(Vertex out, Frame frame, boolean near) {
        Shell shell = near ? NEAR : FAR;
        float radius = frame.radius();
        for (int point : shell.triangles()) {
            int v = point * 3;
            out.put(shell.xyz()[v] * radius, shell.xyz()[v + 1] * radius, shell.xyz()[v + 2] * radius, SHADOW);
        }
    }

    static void rim(Vertex out, Frame frame, double x, double y, double z,
                    double distance, boolean near, boolean animation) {
        if (frame.ignition() == 0) {
            return;
        }

        View view = View.from(x, y, z, distance);
        // Place the strokes near the sphere's apparent tangent, including perspective shift at close range.
        double ratio = frame.radius() / distance;
        double depth = frame.radius() * ratio + 0.075;
        double tangent = frame.radius() * Math.sqrt(1.0 - ratio * ratio);
        double perimeter = mix(4.98, tangent + 0.106, frame.opened());
        float approach = (1.0F - frame.opened()) * 0.62F;
        for (Cut cut : RIM) {
            int slices = near ? 18 : 10;
            Stroke last = sample(cut, frame, perimeter, approach, 0.0);
            for (int segment = 1; segment <= slices; segment++) {
                Stroke next = sample(cut, frame, perimeter, approach, segment / (double) slices);
                feather(out, view, last, next, depth, cut.rgb());
                last = next;
            }
        }

        // 关闭本地动画时不绘制内落束，即使静态帧已处于完全展开阶段。
        if (animation && near && frame.opened() > 0.95F) {
            drawInfall(out, view, frame, perimeter, depth);
        }
    }

    private static Stroke sample(Cut cut, Frame frame, double perimeter, float approach, double u) {
        double angle = cut.start() + frame.drift() + approach + cut.span() * u;
        double curl = Math.sin(angle * 7.0 - frame.seconds() * 0.47) * 0.055
                + Math.sin(angle * 21.0 + frame.seconds() * 0.66) * 0.030;
        float taper = (float) Math.pow(Math.sin(Math.PI * u), 0.75);
        float pulse = (float) (0.81 + 0.13 * Math.sin(angle * 5.0 - frame.seconds() * 1.20)
                + 0.06 * Math.sin(angle * 17.0 + frame.seconds() * 0.86));
        float energy = frame.ignition() * taper * pulse * cut.intensity();
        return new Stroke(angle, perimeter + curl, energy, 0.13F + taper * 0.16F);
    }

    private static void feather(Vertex out, View view, Stroke a, Stroke b, double depth, int rgb) {
        int nearA = color(rgb, a.weight() * 0.40F);
        int nearB = color(rgb, b.weight() * 0.40F);
        band(out, view, a, b, depth, -0.75, 0.0, rgb, nearA, rgb, nearB);
        band(out, view, a, b, depth, 0.0, 1.0, nearA, rgb, nearB, rgb);
        band(out, view, a, b, depth, -0.28, 0.24,
                color(rgb, a.weight() * 0.78F), color(rgb, a.weight() * 0.78F),
                color(rgb, b.weight() * 0.78F), color(rgb, b.weight() * 0.78F));
    }

    private static void band(Vertex out, View view, Stroke a, Stroke b, double depth,
                             double inner, double outer, int ai, int ao, int bi, int bo) {
        double ar1 = a.radius() + inner * a.width();
        double ar2 = a.radius() + outer * a.width();
        double br1 = b.radius() + inner * b.width();
        double br2 = b.radius() + outer * b.width();
        view.point(out, a.angle(), ar1, depth, ai);
        view.point(out, a.angle(), ar2, depth, ao);
        view.point(out, b.angle(), br2, depth, bo);
        view.point(out, a.angle(), ar1, depth, ai);
        view.point(out, b.angle(), br2, depth, bo);
        view.point(out, b.angle(), br1, depth, bi);
    }

    private static void drawInfall(Vertex out, View view, Frame frame, double ring, double depth) {
        for (int i = 0; i < 3; i++) {
            double age = (frame.seconds() + i * 2.53 + 0.19) % 7.9;
            if (age >= 0.88) {
                continue;
            }
            double progress = age / 0.88;
            double theta = 0.61 + i * 2.16 + frame.drift() + progress * 0.41;
            double head = ring + 0.43 - 0.69 * ease(progress);
            double tail = head + 0.17;
            int hot = color(0xa6befa, (float) Math.sin(progress * Math.PI) * 0.74F);
            for (int side = -1; side <= 1; side += 2) {
                view.point(out, theta - 0.075, tail, depth, 0x9aabf2);
                view.point(out, theta - 0.026 + side * 0.011, head + 0.063, depth, hot);
                view.point(out, theta, head, depth, 0x9aabf2);
            }
        }
    }

    private static float ease(double t) {
        double u = Math.max(0.0, Math.min(1.0, t));
        return (float) (u * u * (3.0 - 2.0 * u));
    }

    private static double mix(double a, double b, float t) {
        return a + (b - a) * t;
    }

    private static int color(int rgb, float alpha) {
        return Math.round(alpha * 255) << 24 | rgb;
    }

    private static Shell makeShell(int slices, int stacks) {
        float[] xyz = new float[(stacks + 1) * slices * 3];
        int[] tris = new int[6 * (stacks - 1) * slices];
        for (int i = 0; i <= stacks; i++) {
            double latitude = Math.PI * i / stacks;
            double width = Math.sin(latitude);
            for (int j = 0; j < slices; j++) {
                double azimuth = TAU * j / slices;
                double chipped = 1.0 + width * (0.016 * Math.sin(azimuth * 5.0 + latitude * 2.4)
                        + 0.008 * Math.cos(azimuth * 11.0 - latitude * 4.8));
                int vertex = (i * slices + j) * 3;
                xyz[vertex] = (float) (Math.cos(azimuth) * width * chipped);
                xyz[vertex + 1] = (float) (Math.cos(latitude) * chipped);
                xyz[vertex + 2] = (float) (Math.sin(azimuth) * width * chipped);
            }
        }
        int index = 0;
        for (int i = 0; i < stacks; i++) {
            for (int j = 0; j < slices; j++) {
                int a = i * slices + j;
                int b = i * slices + (j + 1) % slices;
                int c = b + slices;
                int d = a + slices;
                if (i > 0) {
                    tris[index++] = a;
                    tris[index++] = b;
                    tris[index++] = c;
                }
                if (i < stacks - 1) {
                    tris[index++] = a;
                    tris[index++] = c;
                    tris[index++] = d;
                }
            }
        }
        return new Shell(xyz, tris);
    }
}

