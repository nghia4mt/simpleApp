/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.extension.messenger;

import android.content.Context;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.messenger.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Mark as read button: while Hide read receipts holds a chat's "Seen" back, the chat's top bar
 * gets Messenger's own Mark as read icon. Opening the chat sends nothing; tapping the button sends
 * the held "Seen" once through Messenger's own read job.
 */
@SuppressWarnings("unused")
public final class MarkReadButton {
    /** Messenger shows at most three buttons in a chat's top bar. */
    public static final int MOST_BUTTONS = 3;
    /** Maximum number of chats whose held Seen is retained (LRU eviction). */
    public static final int MOST_HELD = 32;
    /** Test tag assigned to the injected button in the top bar. */
    public static final String VIEW_TAG = "simpleapp_mark_read_button";
    /** Test tag Messenger gives the chat details button. */
    public static final String DETAILS_TAG = "settings_button";
    /** Test tags of call buttons that stay untouched. */
    static final String[] CALL_TAGS = {
            "audio_call_button",
            "audio_call_button_green_dot",
            "audio_call_button_green_icon_and_subheader",
            "call_request_button",
            "video_call_button"
    };
    private static final String META_AI_TAG = "thread_view_meta_ai_button";
    private static final String GROUP_HOME = "HomebaseRepository";
    private static final int MOST_LAYERS = 3;

    private static final String LABEL_VI = "Đánh dấu đã xem";
    private static final String TOAST_DONE_VI = "Đã gửi trạng thái đã xem";
    private static final String TOAST_NOTHING_VI = "Chưa có tin mới cần đánh dấu đã xem";

    static final class Tag {
        final WeakReference<Object> session;
        final WeakReference<Object> thread;

        Tag(Object session, Object thread) {
            this.session = new WeakReference<>(session);
            this.thread = new WeakReference<>(thread);
        }
    }

    static final class HeldSeen {
        final WeakReference<Object> session;
        final WeakReference<Object> handler;
        final String messageId;

        HeldSeen(Object session, Object handler, String messageId) {
            this.session = new WeakReference<>(session);
            this.handler = new WeakReference<>(handler);
            this.messageId = messageId;
        }
    }

    static final Map<Object, HeldSeen> held = new LinkedHashMap<Object, HeldSeen>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, HeldSeen> eldest) {
            return size() > MOST_HELD;
        }
    };

    private static final ThreadLocal<Boolean> replaying = new ThreadLocal<>();
    private static final ThreadLocal<Object[]> entered = new ThreadLocal<>();

    private MarkReadButton() {
    }

    /** Returns true when both Hide read receipts and Mark as read button are active. */
    public static boolean shown() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_READ_RECEIPTS.get() && Settings.MARK_READ_BUTTON.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** True while a button tap is replaying the held Seen so the hook lets it through once. */
    public static boolean replaying() {
        return Boolean.TRUE.equals(replaying.get());
    }

    /** Records a suppressed Seen event for later replay when the user taps the button. */
    public static void hold(
            @Nullable Object session,
            @Nullable Object thread,
            @Nullable Object handler,
            @Nullable String messageId
    ) {
        if (session == null || thread == null || handler == null) {
            return;
        }
        if (Utils.isContextSet()) {
            try {
                if (!Settings.HIDE_READ_RECEIPTS.get()) {
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        synchronized (held) {
            held.put(thread, new HeldSeen(session, handler, messageId));
        }
    }

    /** Adds the button to the older plugin top bar list if enabled. */
    public static void add(List<Object> buttons, Object socket) {
        if (buttons == null || socket == null || !shown()) {
            return;
        }
        try {
            place(buttons, build(socket));
        } catch (Throwable error) {
            Logger.printException(() -> "MarkReadButton: failed to add button", error);
        }
    }

    /** Records the chat context handed to the newer top bar factory on entry. */
    public static void enter(Object session, Object thread, Object mig) {
        entered.set(new Object[]{session, thread, mig});
    }

    /** Adds the button to a copy of the newer top bar factory's button list. */
    public static List<Object> addTo(List<Object> buttons) {
        Object[] chat = entered.get();
        entered.remove();
        if (buttons == null || !shown() || chat == null) {
            return buttons == null ? Collections.emptyList() : buttons;
        }
        try {
            Object built = button(chat[0], chat[1], chat[2]);
            if (built == null) {
                return buttons;
            }
            List<Object> copy = new ArrayList<>(buttons);
            return place(copy, built) ? copy : buttons;
        } catch (Throwable error) {
            Logger.printException(() -> "MarkReadButton: failed to add button to factory list", error);
            return buttons;
        }
    }

    static boolean place(List<Object> buttons, @Nullable Object button) throws IllegalAccessException {
        if (button == null) {
            return false;
        }
        int count = 0;
        int details = -1;
        int spare = -1;
        for (int i = 0; i < buttons.size(); i++) {
            Object heldItem = buttons.get(i);
            if (heldItem == null) {
                continue;
            }
            if (++count > MOST_BUTTONS) {
                continue;
            }
            if (details < 0 && hasTag(heldItem, DETAILS_TAG)) {
                details = i;
            } else if ((heldItem.getClass() == button.getClass() || givesWay(heldItem)) && !isCall(heldItem)) {
                spare = i;
            }
        }
        if (details >= 0 && count >= MOST_BUTTONS) {
            buttons.set(details, button);
        } else if (details >= 0) {
            buttons.add(details, button);
        } else if (count < MOST_BUTTONS) {
            buttons.add(button);
        } else if (spare >= 0) {
            buttons.set(spare, button);
        } else {
            return false;
        }
        return true;
    }

    static boolean givesWay(Object button) throws IllegalAccessException {
        if (hasTag(button, META_AI_TAG)) {
            return true;
        }
        for (Object layer : layers(button)) {
            for (Class<?> type = layer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && GROUP_HOME.equals(field.getType().getSimpleName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static List<Object> layers(Object button) throws IllegalAccessException {
        List<Object> result = new ArrayList<>(2);
        for (Object layer = button; layer != null && result.size() < MOST_LAYERS && !result.contains(layer); layer = wrapped(layer)) {
            result.add(layer);
        }
        return result;
    }

    @Nullable
    static Object wrapped(Object button) throws IllegalAccessException {
        Class<?> own = button.getClass();
        for (Class<?> type = own; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                Class<?> heldType = field.getType();
                if (Modifier.isStatic(field.getModifiers())
                        || heldType == Object.class
                        || heldType == own
                        || heldType.isInterface()
                        || !heldType.isAssignableFrom(own)) {
                    continue;
                }
                field.setAccessible(true);
                Object inner = field.get(button);
                if (inner != null && inner != button) {
                    return inner;
                }
            }
        }
        return null;
    }

    static boolean isCall(Object button) throws IllegalAccessException {
        for (String tag : CALL_TAGS) {
            if (hasTag(button, tag)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasTag(Object button, String tag) throws IllegalAccessException {
        for (Object layer : layers(button)) {
            for (Class<?> type = layer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) {
                        continue;
                    }
                    field.setAccessible(true);
                    if (tag.equals(field.get(layer))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Stub rewritten by HideReadReceiptsPatch to build the button from the older top bar socket. */
    static Object build(Object socket) {
        return null;
    }

    /** Stub rewritten by HideReadReceiptsPatch to build the button from Messenger's top bar classes. */
    static Object button(Object session, Object thread, Object mig) {
        return null;
    }

    @Nullable
    public static Object tag(@Nullable Object session, @Nullable Object thread) {
        return session == null || thread == null ? null : new Tag(session, thread);
    }

    public static String label() {
        return LABEL_VI;
    }

    /**
     * Handles taps on the injected Mark as read button in Messenger's shared top bar listener.
     * Returns false for Messenger's own buttons.
     */
    public static boolean clicked(@Nullable Object tag, @Nullable View view) {
        if (!(tag instanceof Tag)) {
            return false;
        }
        try {
            boolean sent = markRead((Tag) tag);
            Context context = view != null ? view.getContext() : Utils.getContext();
            if (context != null) {
                Toast.makeText(context, sent ? TOAST_DONE_VI : TOAST_NOTHING_VI, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable error) {
            Logger.printException(() -> "MarkReadButton: failed to mark chat as read", error);
        }
        return true;
    }

    static boolean markRead(Tag tag) throws ReflectiveOperationException {
        return sendHeld(tag.session.get(), tag.thread.get());
    }

    static boolean sendHeld(@Nullable Object session, @Nullable Object thread) throws ReflectiveOperationException {
        if (session == null || thread == null) {
            return false;
        }
        HeldSeen seen;
        synchronized (held) {
            seen = held.get(thread);
        }
        Object handler = seen == null ? null : seen.handler.get();
        if (handler == null || !session.equals(seen.session.get())) {
            return false;
        }
        Method send = readJob(handler.getClass(), session);
        if (send == null) {
            return false;
        }
        replaying.set(Boolean.TRUE);
        try {
            send.invoke(null, session, handler, seen.messageId);
        } finally {
            replaying.remove();
        }
        synchronized (held) {
            held.remove(thread, seen);
        }
        return true;
    }

    @Nullable
    static Method readJob(Class<?> handler, Object session) {
        Method found = null;
        for (Method method : handler.getDeclaredMethods()) {
            Class<?>[] params = method.getParameterTypes();
            if (!Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != void.class
                    || params.length != 3
                    || !params[0].isInstance(session)
                    || params[1] != handler
                    || params[2] != String.class) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = method;
        }
        if (found != null) {
            found.setAccessible(true);
        }
        return found;
    }
}
