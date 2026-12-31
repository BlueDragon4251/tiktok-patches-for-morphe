package app.morphe.extension.tiktok.theme;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class RepostSurfaceTest {
    private static final int SURFACE = 0xD90D2636;
    private static final int TEXT = 0xFFF2FBFF;

    @Test
    public void nativeWhiteBorderAndGrayFillUseOneSurfaceWithoutASecondLabelBox() {
        float[] matrix = FeedOverlayContrast.Repost.palette(SURFACE, TEXT, false);
        assertEquals(0xFF0D2636, filter(matrix, 0xFFFFFFFF));
        assertEquals(0xFF0D2636, filter(matrix, 0xFF000000));
        assertEquals(0xD00D2636, filter(matrix, 0xD0BEBEBE));
        assertEquals(TEXT, filter(matrix, 0xFF00FFFF));
        assertEquals(0xFF80919B, filter(matrix, 0xFF7FFFFF)); // half-covered edge
        assertEquals(0, filter(matrix, 0) >>> 24);
    }

    @Test
    public void translucentButtonGetsMoreContrastButKeepsTransparentCorners() {
        float[] matrix = FeedOverlayContrast.Repost.palette(SURFACE, TEXT, true);
        assertEquals(0x800D2636, filter(matrix, 0x40FFFFFF));
        assertEquals(TEXT, filter(matrix, 0xFF00FFFF));
        assertEquals(0, filter(matrix, 0) >>> 24);
    }

    private static int filter(float[] matrix, int argb) {
        int[] channels = new int[4];
        for (int i = 0; i < 4; i++) {
            int row = 5 * i;
            float value = matrix[row] * ((argb >>> 16) & 255)
                    + matrix[row + 1] * ((argb >>> 8) & 255)
                    + matrix[row + 2] * (argb & 255)
                    + matrix[row + 3] * (argb >>> 24) + matrix[row + 4];
            channels[i] = Math.max(0, Math.min(255, Math.round(value)));
        }
        return channels[3] << 24 | channels[0] << 16 | channels[1] << 8 | channels[2];
    }
}
