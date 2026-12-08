package dev.voidcore.logic;

public record VoidTntVolume(int minX, int minY, int minZ, int size) {

    public static final int MIN_SIZE = 1;
    public static final int MAX_SIZE = 16;

    private static final int CHUNK_WIDTH = 16;

    public VoidTntVolume {
        if (size < MIN_SIZE || size > MAX_SIZE) {
            throw new IllegalArgumentException("size 必须在 " + MIN_SIZE + ".." + MAX_SIZE + "，收到 " + size);
        }
    }

    public static VoidTntVolume at(int x, int y, int z, int size,
                                   int minBuildY, int maxBuildYExclusive) {
        int edge = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));

        int buildHeight = maxBuildYExclusive - minBuildY;
        if (buildHeight < edge) {

            edge = Math.max(MIN_SIZE, buildHeight);
        }

        int chunkMinX = chunkMin(x);
        int chunkMinZ = chunkMin(z);
        int volumeMinX = clampHorizontal(x - edge / 2, chunkMinX, edge);
        int volumeMinZ = clampHorizontal(z - edge / 2, chunkMinZ, edge);

        int volumeMinY;
        if (buildHeight <= 0) {

            volumeMinY = minBuildY;
        } else {
            volumeMinY = clamp(y - edge / 2, minBuildY, maxBuildYExclusive - edge);
        }

        return new VoidTntVolume(volumeMinX, volumeMinY, volumeMinZ, edge);
    }

    public static int chunkMin(int coord) {
        return coord - Math.floorMod(coord, CHUNK_WIDTH);
    }

    private static int clampHorizontal(int candidate, int chunkMin, int edge) {
        int maxStart = chunkMin + CHUNK_WIDTH - edge;
        return clamp(candidate, chunkMin, maxStart);
    }

    private static int clamp(int value, int lo, int hi) {
        if (value < lo) {
            return lo;
        }
        return Math.min(value, hi);
    }

    public int maxX() {
        return minX + size - 1;
    }

    public int maxY() {
        return minY + size - 1;
    }

    public int maxZ() {
        return minZ + size - 1;
    }

    public int count() {
        return size * size * size;
    }

    public boolean contains(int bx, int by, int bz) {
        return bx >= minX && bx <= maxX()
                && by >= minY && by <= maxY()
                && bz >= minZ && bz <= maxZ();
    }

    public int indexOf(int bx, int by, int bz) {
        if (!contains(bx, by, bz)) {
            return -1;
        }
        return ((by - minY) * size + (bz - minZ)) * size + (bx - minX);
    }

    public int xAt(int index) {
        return minX + Math.floorMod(index, size);
    }

    public int zAt(int index) {
        return minZ + Math.floorMod(Math.floorDiv(index, size), size);
    }

    public int yAt(int index) {
        return minY + Math.floorDiv(index, size * size);
    }
}
