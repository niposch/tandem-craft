package dev.tandemcraft.input;

/**
 * Pluggable input device bound to a {@link dev.tandemcraft.session.PlayerSlot}.
 * Milestone 1 supports Keyboard+Mouse and Controlify controllers;
 * Milestone 3 will add Windows Raw Input per-device keyboard & mouse bindings.
 */
public sealed interface InputDevice permits
        InputDevice.Unassigned,
        InputDevice.KeyboardMouse,
        InputDevice.ControlifyController {

    String id();

    String displayName();

    boolean isKeyboardMouse();

    boolean isController();

    record Unassigned() implements InputDevice {
        public static final Unassigned INSTANCE = new Unassigned();

        @Override
        public String id() {
            return "unassigned";
        }

        @Override
        public String displayName() {
            return "Unassigned";
        }

        @Override
        public boolean isKeyboardMouse() {
            return false;
        }

        @Override
        public boolean isController() {
            return false;
        }
    }

    record KeyboardMouse() implements InputDevice {
        public static final KeyboardMouse INSTANCE = new KeyboardMouse();

        @Override
        public String id() {
            return "kbm:primary";
        }

        @Override
        public String displayName() {
            return "Keyboard + Mouse";
        }

        @Override
        public boolean isKeyboardMouse() {
            return true;
        }

        @Override
        public boolean isController() {
            return false;
        }
    }

    record ControlifyController(String controllerUid, String controllerName) implements InputDevice {
        @Override
        public String id() {
            return "controlify:" + controllerUid;
        }

        @Override
        public String displayName() {
            return controllerName != null && !controllerName.isBlank() ? controllerName : "Controller";
        }

        @Override
        public boolean isKeyboardMouse() {
            return false;
        }

        @Override
        public boolean isController() {
            return true;
        }
    }
}
