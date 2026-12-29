package work.velox.launcher.navigation;

import com.valhalla.valhalla.ValhallaActor;

// The 0.3.1 AAR exposes its raw actor as a public JVM type with Kotlin
// internal metadata. Keep this version-specific dependency at one boundary.
// Per-call configs keep the graph pinned and carry no network endpoints.
final class ValhallaBridge {
    private ValhallaBridge() {}

    static String route(String request, String configPath) {
        return new ValhallaActor(configPath).route(request);
    }
}
