package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VoidTntVolumeTest {

    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    @Test
    void sizeOneCoversOnlyItself() {
        VoidTntVolume v = VoidTntVolume.at(5, 64, 7, 1, MIN_Y, MAX_Y);
        assertEquals(5, v.minX());
        assertEquals(64, v.minY());
        assertEquals(7, v.minZ());
        assertEquals(1, v.count());
        assertEquals(0, v.indexOf(5, 64, 7));
    }

    @Test
    void sizeSixteenFillsWholeChunkCrossSection() {

        for (int x : new int[]{-1, -16, 15, 0, -100, 12345}) {
            VoidTntVolume v = VoidTntVolume.at(x, 0, x, 16, MIN_Y, MAX_Y);
            assertEquals(VoidTntVolume.chunkMin(x), v.minX(), "x=" + x);
            assertEquals(VoidTntVolume.chunkMin(x) + 15, v.maxX(), "x=" + x);
            assertEquals(4096, v.count());
        }
    }

    @Test
    void negativeCoordinateChunking() {
        assertEquals(-16, VoidTntVolume.chunkMin(-1));
        assertEquals(-16, VoidTntVolume.chunkMin(-16));
        assertEquals(0, VoidTntVolume.chunkMin(-0));
        assertEquals(0, VoidTntVolume.chunkMin(15));
        assertEquals(16, VoidTntVolume.chunkMin(16));
    }

    @Test
    void horizontalCenteredThenClamped() {
        // 居中后仍在本区块内的两种情形。
        assertEquals(-9, VoidTntVolume.at(-7, 0, -7, 4, MIN_Y, MAX_Y).minX());

        // 居中即触到区块首：候选 -16 正好等于 -16..-1 区块的下界。
        assertEquals(-16, VoidTntVolume.at(-14, 0, -14, 4, MIN_Y, MAX_Y).minX());

        // 负区块右边缘：x=-1 属 -16..-1 区块，居中候选 -3 溢出，被夹回 -4（区块尾）。
        assertEquals(-4, VoidTntVolume.at(-1, 0, -1, 4, MIN_Y, MAX_Y).minX());

        // x=0 属 0..15 区块：居中候选 -2 越界，夹到区块首 0。
        assertEquals(0, VoidTntVolume.at(0, 0, 0, 4, MIN_Y, MAX_Y).minX());
        assertEquals(0, VoidTntVolume.at(1, 0, 1, 4, MIN_Y, MAX_Y).minX());
    }

    @Test
    void verticalClampedToBuildRange() {
        VoidTntVolume low = VoidTntVolume.at(0, -64, 0, 16, MIN_Y, MAX_Y);
        assertEquals(MIN_Y, low.minY());
        assertEquals(MIN_Y + 15, low.maxY());

        VoidTntVolume high = VoidTntVolume.at(0, 319, 0, 16, MIN_Y, MAX_Y);
        assertEquals(MAX_Y - 16, high.minY());
        assertEquals(319, high.maxY());

        assertEquals(56, VoidTntVolume.at(0, 64, 0, 16, MIN_Y, MAX_Y).minY());
    }

    @Test
    void shortDimensionShrinksInsteadOfExpanding() {

        VoidTntVolume v = VoidTntVolume.at(0, -64, 0, 16, -64, -56);
        assertEquals(8, v.size());
        assertEquals(-64, v.minY());
        assertEquals(-57, v.maxY());
        assertEquals(512, v.count());
    }

    @Test
    void degenerateDimensionDoesNotThrow() {
        VoidTntVolume v = VoidTntVolume.at(0, 0, 0, 8, 0, 0);
        assertEquals(1, v.size());
        assertEquals(0, v.minY());
    }

    @Test
    void sizeOutOfRecordRangeThrows() {
        assertThrows(IllegalArgumentException.class, () -> new VoidTntVolume(0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new VoidTntVolume(0, 0, 0, 17));
    }

    @Test
    void indexRoundTrip() {
        VoidTntVolume v = VoidTntVolume.at(-7, 64, -7, 4, MIN_Y, MAX_Y);
        int seen = 0;
        for (int i = 0; i < v.count(); i++) {
            int x = v.xAt(i);
            int y = v.yAt(i);
            int z = v.zAt(i);
            assertTrue(v.contains(x, y, z), "index " + i);
            assertEquals(i, v.indexOf(x, y, z), "index " + i);
            seen++;
        }
        assertEquals(64, seen);
        assertEquals(-1, v.indexOf(v.minX() - 1, v.minY(), v.minZ()));
        assertFalse(v.contains(v.maxX() + 1, v.minY(), v.minZ()));
    }
}
