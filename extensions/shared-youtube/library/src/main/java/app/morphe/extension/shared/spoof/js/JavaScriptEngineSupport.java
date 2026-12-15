package app.morphe.extension.shared.spoof.js;

@SuppressWarnings("unused")
public class JavaScriptEngineSupport {
    private static volatile boolean DEVICE_SUPPORTS_JS_ENGINE = false;

    public static boolean supportsJavaScriptEngine() {
        return DEVICE_SUPPORTS_JS_ENGINE;
    }

    public static void setDeviceSupportsJsEngine(boolean value) {
        DEVICE_SUPPORTS_JS_ENGINE = value;
    }
}
