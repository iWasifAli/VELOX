package work.velox.launcher;

import android.content.Context;
import android.speech.SpeechRecognizer;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowSpeechRecognizer;

// Android exposes the on-device API at 31. Robolectric 4.14.1 only binds these
// two shadow methods from 33. Use its real simulated recognizer on Android 12 too.
@Implements(value = SpeechRecognizer.class, minSdk = 31, maxSdk = 32)
public class Voice12Shadow extends ShadowSpeechRecognizer {
    @Implementation
    protected static boolean isOnDeviceRecognitionAvailable(Context context) {
        return ShadowSpeechRecognizer.isOnDeviceRecognitionAvailable(context);
    }

    @Implementation
    protected static SpeechRecognizer createOnDeviceSpeechRecognizer(Context context) {
        return ShadowSpeechRecognizer.createOnDeviceSpeechRecognizer(context);
    }
}
