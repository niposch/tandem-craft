package dev.tandemcraft.context;

import dev.tandemcraft.mixin.accessor.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;

import java.util.HashMap;
import java.util.Map;

/**
 * Isolated per-player snapshot of Minecraft's global {@link KeyMapping} states.
 * Swapped in/out inside {@link ContextScope} so multiple local players never collide on key presses.
 */
public final class PlayerKeyState {
    private final Map<String, KeySnapshot> snapshots = new HashMap<>();

    public void captureFromGlobal() {
        Map<String, KeyMapping> all = KeyMappingAccessor.tandem$getAll();
        snapshots.clear();
        for (Map.Entry<String, KeyMapping> entry : all.entrySet()) {
            KeyMapping mapping = entry.getValue();
            KeyMappingAccessor accessor = (KeyMappingAccessor) mapping;
            snapshots.put(entry.getKey(), new KeySnapshot(accessor.tandem$isDown(), accessor.tandem$getClickCount()));
        }
    }

    public void applyToGlobal() {
        Map<String, KeyMapping> all = KeyMappingAccessor.tandem$getAll();
        for (Map.Entry<String, KeyMapping> entry : all.entrySet()) {
            KeyMappingAccessor accessor = (KeyMappingAccessor) entry.getValue();
            KeySnapshot snapshot = snapshots.get(entry.getKey());
            if (snapshot != null) {
                accessor.tandem$setDown(snapshot.down());
                accessor.tandem$setClickCount(snapshot.clickCount());
            } else {
                accessor.tandem$setDown(false);
                accessor.tandem$setClickCount(0);
            }
        }
    }

    public void clearAll() {
        snapshots.clear();
    }

    public record KeySnapshot(boolean down, int clickCount) {}
}
