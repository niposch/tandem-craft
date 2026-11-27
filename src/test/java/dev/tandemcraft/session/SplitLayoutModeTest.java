package dev.tandemcraft.session;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SplitLayoutModeTest {
    @Test
    void singlePlayerUsesFullFramebuffer() {
        List<ViewportRect> rects = SplitLayoutMode.AUTO.computeViewports(1, 1920, 1080, 4);
        assertEquals(1, rects.size());
        assertEquals(new ViewportRect(0, 0, 1920, 1080), rects.get(0));
    }

    @Test
    void twoPlayersWidescreenSplitsSideBySideWithDivider() {
        List<ViewportRect> rects = SplitLayoutMode.AUTO.computeViewports(2, 1920, 1080, 4);
        assertEquals(2, rects.size());
        assertEquals(new ViewportRect(0, 0, 958, 1080), rects.get(0));
        assertEquals(new ViewportRect(962, 0, 958, 1080), rects.get(1));
        assertEquals(4, rects.get(1).x() - (rects.get(0).x() + rects.get(0).width()));
    }

    @Test
    void twoPlayersHorizontalSplitsTopAndBottom() {
        List<ViewportRect> rects = SplitLayoutMode.HORIZONTAL.computeViewports(2, 1920, 1080, 4);
        assertEquals(2, rects.size());
        assertEquals(new ViewportRect(0, 0, 1920, 538), rects.get(0));
        assertEquals(new ViewportRect(0, 542, 1920, 538), rects.get(1));
        // OpenGL bottom-left Y conversion
        assertEquals(542, rects.get(0).glY(1080));
        assertEquals(0, rects.get(1).glY(1080));
    }

    @Test
    void threePlayersAutoUsesConsoleTopFullBottomSplit() {
        List<ViewportRect> rects = SplitLayoutMode.AUTO.computeViewports(3, 1920, 1080, 4);
        assertEquals(3, rects.size());
        assertEquals(1920, rects.get(0).width());
        assertEquals(538, rects.get(0).height());
        assertEquals(958, rects.get(1).width());
        assertEquals(958, rects.get(2).width());
        assertEquals(542, rects.get(1).y());
        assertEquals(542, rects.get(2).y());
    }

    @Test
    void fourPlayersGridSplitsIntoFourNonOverlappingQuadrants() {
        List<ViewportRect> rects = SplitLayoutMode.GRID_2X2.computeViewports(4, 1920, 1080, 4);
        assertEquals(4, rects.size());
        assertEquals(new ViewportRect(0, 0, 958, 538), rects.get(0));
        assertEquals(new ViewportRect(962, 0, 958, 538), rects.get(1));
        assertEquals(new ViewportRect(0, 542, 958, 538), rects.get(2));
        assertEquals(new ViewportRect(962, 542, 958, 538), rects.get(3));
    }
}
