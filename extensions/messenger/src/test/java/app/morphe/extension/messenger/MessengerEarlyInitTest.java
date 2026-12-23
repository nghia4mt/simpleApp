package app.morphe.extension.messenger;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;

import app.morphe.extension.shared.Utils;

/**
 * Verifies MessengerHooks does not trigger BaseSettings.<clinit>() or throw NPE
 * when invoked before Utils.setContext(Context) has completed.
 */
public class MessengerEarlyInitTest {

    @Test
    public void hooksAreSafeBeforeContextIsSet() throws Exception {
        Field contextField = Utils.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previous = contextField.get(null);
        try {
            contextField.set(null, null);
            assertFalse(Utils.isContextSet());

            // Must not throw NullPointerException or ExceptionInInitializerError.
            MessengerHooks.initContext(null);
            assertTrue(MessengerHooks.hideChatAds());
            assertTrue(MessengerHooks.stopAdEvents());
            assertTrue(MessengerHooks.hideTyping());
            assertFalse(MessengerHooks.outgoingTyping(true));
            assertTrue(MessengerHooks.hideChatSeen(null, null, null, "msg-0"));
            assertTrue(MessengerHooks.skipSeenBroadcast());
            assertTrue(MarkReadButton.shown());
        } finally {
            contextField.set(null, previous);
        }
    }
}
