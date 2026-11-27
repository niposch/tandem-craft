package dev.tandemcraft.context;

import dev.tandemcraft.session.ViewportRect;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewportOverrideTest {
    @Test
    void nestedOverridesRestoreCleanly() {
        assertNull(ViewportOverride.current());

        ViewportOverride outer = new ViewportOverride(new ViewportRect(0, 0, 960, 1080), 3.0, 0);
        ViewportOverride inner = new ViewportOverride(new ViewportRect(960, 0, 640, 480), 3.0, 2);

        try (ViewportOverride.Scope s1 = ViewportOverride.push(outer)) {
            assertSame(outer, ViewportOverride.current());
            assertEquals(960, outer.physicalWidth());
            assertEquals(1080, outer.physicalHeight());
            assertEquals(3.0, outer.guiScale());

            try (ViewportOverride.Scope s2 = ViewportOverride.push(inner)) {
                assertSame(inner, ViewportOverride.current());
                assertEquals(2.0, inner.guiScale());
                assertEquals(320, inner.guiScaledWidth());
                assertEquals(240, inner.guiScaledHeight());
            }

            assertSame(outer, ViewportOverride.current());
        }

        assertNull(ViewportOverride.current());
    }

    @Test
    void autoGuiScaleDownscalesSmallPanesSoMenusFit() {
        double scale = ViewportOverride.computeEffectiveGuiScale(640, 540, 4.0, 0);
        assertEquals(2.0, scale);
    }
}
