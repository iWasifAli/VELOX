import org.junit.runner.JUnitCore;
import org.junit.runner.Request;

/** Repeat the Compose journeys against both SDKs in a single host JVM. */
class SettingsReplay {
    public static void main(String[] args) throws ClassNotFoundException {
        var suite = Class.forName("work.velox.launcher.sync.ConnectedSettingsTest");
        String[] methods = {
            "approvedControlsMirrorTheDockAndPreserveLocalShortcutsWithoutSending",
            "changingUnitsDuringADownloadKeepsTheNewControlsForReview",
            "losingFocusDiscardsALateThemeAndTheNextDeletionNeedsManualReview",
            "changingNetworksRequiresFreshValidationAndANewDownload"
        };
        int attempts = 0;
        int failures = 0;
        for (int cycle = 1; cycle <= 25; cycle++) {
            for (String method : methods) {
                // Robolectric leaves the highest configured SDK unsuffixed.
                for (String suffix : new String[]{"[29]", ""}) {
                    String name = method + suffix;
                    attempts++;
                    var result = new JUnitCore().run(Request.method(suite, name));
                    if (result.getRunCount() != 1 || !result.wasSuccessful() ||
                            result.getIgnoreCount() != 0 || result.getAssumptionFailureCount() != 0) {
                        failures++;
                        System.err.printf("Failed cycle %d %s%n", cycle, name);
                        for (var failure : result.getFailures()) {
                            System.err.println(failure.getException().getClass().getName());
                            for (var frame : failure.getException().getStackTrace()) {
                                if (frame.getClassName().equals(suite.getName())) System.err.println(frame);
                            }
                        }
                    }
                }
            }
        }
        System.out.printf("Settings replay completed %d attempts with %d failures%n", attempts, failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
