package app.morphe.extension.gboard.habits;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Local, privacy-first typing habit learner adapted from GBrams v1.3.7:
 *  - Tracks Vietnamese & English word frequencies, N-gram (word -> nextWord) pairs,
 *    beginning-of-sentence (BOS) starters, analyzed sentence count, and delete-retype
 *    auto-correction rules (typo -> correct word).
 *  - Delays committing newly typed words by 25 seconds so deleted typos are never learned;
 *    flushes pending words cleanly when switching fields or hiding the keyboard.
 *  - Persists locally only (with atomic .bak backup) and never leaves the device.
 */
public final class HabitLearner {
    public static final long PENDING_COMMIT_DELAY_MS = 25_000L;
    private static final long RETYPE_WINDOW_MS = 12_000L;
    private static final int MAX_WORDS = 4_000;
    private static final int MAX_NGRAMS = 6_000;
    private static final int MAX_CORRECTIONS = 500;
    private static final String FILE_NAME = "simpleapp_gboard_habits.json";
    private static final String BAK_NAME = "simpleapp_gboard_habits.json.bak";

    public static final class WordStat {
        public final String word;
        public final int count;
        public final boolean vietnamese;

        public WordStat(String word, int count, boolean vietnamese) {
            this.word = word;
            this.count = count;
            this.vietnamese = vietnamese;
        }
    }

    public static final class NgramStat {
        public final String pair;
        public final int count;

        public NgramStat(String pair, int count) {
            this.pair = pair;
            this.count = count;
        }
    }

    public static final class CorrectionRule {
        public final String typo;
        public final String correction;

        public CorrectionRule(String typo, String correction) {
            this.typo = typo;
            this.correction = correction;
        }
    }

    public static final class StatsSummary {
        public final int viWords;
        public final int enWords;
        public final int totalWords;
        public final int accentedViWords;
        public final int unaccentedWords;
        public final int frequentWords;
        public final int ngramCount;
        public final int bosCount;
        public final int highFreqNgramCount;
        public final int correctionCount;
        public final int sentencesAnalyzed;
        public final float avgDensity;

        StatsSummary(
                int viWords,
                int enWords,
                int accentedViWords,
                int unaccentedWords,
                int frequentWords,
                int ngramCount,
                int bosCount,
                int highFreqNgramCount,
                int correctionCount,
                int sentencesAnalyzed) {
            this.viWords = viWords;
            this.enWords = enWords;
            this.totalWords = viWords + enWords;
            this.accentedViWords = accentedViWords;
            this.unaccentedWords = unaccentedWords;
            this.frequentWords = frequentWords;
            this.ngramCount = ngramCount;
            this.bosCount = bosCount;
            this.highFreqNgramCount = highFreqNgramCount;
            this.correctionCount = correctionCount;
            this.sentencesAnalyzed = sentencesAnalyzed;
            this.avgDensity = sentencesAnalyzed > 0
                    ? (float) ngramCount / (float) sentencesAnalyzed
                    : 0f;
        }
    }

    private static final class PendingWord {
        final String word;
        @Nullable final String prevWord;
        final boolean isBos;
        final long readyAtMs;

        PendingWord(String word, @Nullable String prevWord, boolean isBos, long readyAtMs) {
            this.word = word;
            this.prevWord = prevWord;
            this.isBos = isBos;
            this.readyAtMs = readyAtMs;
        }
    }

    private static final Object LOCK = new Object();
    private static final Map<String, Integer> WORD_COUNTS = new LinkedHashMap<>();
    private static final Map<String, Integer> NGRAM_COUNTS = new LinkedHashMap<>();
    private static final Map<String, Integer> BOS_COUNTS = new LinkedHashMap<>();
    private static final Map<String, String> AUTO_CORRECTIONS = new LinkedHashMap<>();
    private static final List<PendingWord> PENDING_QUEUE = new ArrayList<>();

    private static int sSentencesAnalyzed = 0;
    private static boolean sLoaded = false;
    private static boolean sDirty = false;
    @Nullable private static Context sAppContext;
    @Nullable private static String sPrevCommittedWord;
    private static boolean sAtSentenceStart = true;

    @Nullable private static String sLastDeletedWord;
    private static long sLastDeletedAtMs = 0L;

    @Nullable private static Handler sMainHandler;
    private static final Runnable FLUSH_DUE_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            flushDuePending(SystemClock.uptimeMillis());
        }
    };

    private HabitLearner() {}

    public static void ensureLoaded(@Nullable Context ctx) {
        synchronized (LOCK) {
            if (ctx != null) {
                Context app = ctx.getApplicationContext();
                sAppContext = app != null ? app : ctx;
            }
            if (sLoaded || sAppContext == null) return;
            sLoaded = true;
            loadFromDiskLocked(sAppContext);
        }
    }

    public static void onSessionBoundary(@Nullable Context ctx) {
        ensureLoaded(ctx);
        flushAllPending(ctx);
        synchronized (LOCK) {
            sPrevCommittedWord = null;
            sAtSentenceStart = true;
            sLastDeletedWord = null;
            sLastDeletedAtMs = 0L;
        }
    }

    /**
     * Records a word committed before a trigger (Space, Enter, or punctuation).
     */
    public static void recordCommittedWord(
            @Nullable Context ctx,
            @Nullable String rawWord,
            @Nullable String trigger,
            boolean enabled) {
        recordCommittedWordAt(ctx, rawWord, trigger, enabled, SystemClock.uptimeMillis());
    }

    /** Package-private overload with explicit timestamp for deterministic unit testing. */
    public static void recordCommittedWordAt(
            @Nullable Context ctx,
            @Nullable String rawWord,
            @Nullable String trigger,
            boolean enabled,
            long nowMs) {
        if (!enabled) return;
        ensureLoaded(ctx);
        String word = normalizeWord(rawWord);
        if (word == null) {
            if (isSentenceEndingTrigger(trigger)) {
                synchronized (LOCK) {
                    sPrevCommittedWord = null;
                    sAtSentenceStart = true;
                }
            }
            return;
        }

        boolean sentenceEnds = isSentenceEndingTrigger(trigger);
        synchronized (LOCK) {
            // Check delete-and-retype pattern (e.g. "khogn" -> deleted -> "không")
            if (sLastDeletedWord != null && (nowMs - sLastDeletedAtMs) <= RETYPE_WINDOW_MS) {
                if (isLikelyTypoPair(sLastDeletedWord, word)) {
                    AUTO_CORRECTIONS.put(sLastDeletedWord.toLowerCase(Locale.ROOT), word);
                    trimMap(AUTO_CORRECTIONS, MAX_CORRECTIONS);
                    sDirty = true;
                }
                sLastDeletedWord = null;
                sLastDeletedAtMs = 0L;
            }

            PENDING_QUEUE.add(new PendingWord(
                    word,
                    sAtSentenceStart ? null : sPrevCommittedWord,
                    sAtSentenceStart,
                    nowMs + PENDING_COMMIT_DELAY_MS));

            if (sentenceEnds) {
                sSentencesAnalyzed++;
                sPrevCommittedWord = null;
                sAtSentenceStart = true;
                sDirty = true;
            } else {
                sPrevCommittedWord = word;
                sAtSentenceStart = false;
            }
        }
        scheduleFlush();
    }

    /**
     * Called when user deletes a word (Backspace). Cancels any pending 25s habit entry
     * for that word so typos aren't learned, and remembers it briefly for delete-retype rules.
     */
    public static void onWordDeleted(@Nullable String deletedWord) {
        onWordDeletedAt(deletedWord, SystemClock.uptimeMillis());
    }

    public static void onWordDeletedAt(@Nullable String deletedWord, long nowMs) {
        String word = normalizeWord(deletedWord);
        if (word == null) return;
        synchronized (LOCK) {
            for (int i = PENDING_QUEUE.size() - 1; i >= 0; i--) {
                if (PENDING_QUEUE.get(i).word.equalsIgnoreCase(word)) {
                    PENDING_QUEUE.remove(i);
                    break;
                }
            }
            sLastDeletedWord = word;
            sLastDeletedAtMs = nowMs;
        }
    }

    /**
     * Looks up a learned auto-correction rule (e.g. "khogn" -> "không").
     */
    @Nullable
    public static String lookupLearnedCorrection(@Nullable Context ctx, @Nullable String token) {
        if (token == null || token.length() < 2) return null;
        ensureLoaded(ctx);
        String lower = token.toLowerCase(Locale.ROOT);
        synchronized (LOCK) {
            String replacement = AUTO_CORRECTIONS.get(lower);
            if (replacement == null || replacement.equalsIgnoreCase(token)) {
                return null;
            }
            if (token.equals(token.toUpperCase(Locale.ROOT)) && !token.equals(lower)) {
                return replacement.toUpperCase(Locale.ROOT);
            }
            if (Character.isUpperCase(token.charAt(0)) && replacement.length() > 0) {
                return Character.toUpperCase(replacement.charAt(0)) + replacement.substring(1);
            }
            return replacement;
        }
    }

    /**
     * Looks up a matching word from the learned habit vocabulary (WORD_COUNTS + NGRAM_COUNTS)
     * when the user types an unaccented form (e.g. "duoc" -> "được") or a 1-char typo
     * (e.g. "ngheim" -> "nghiêm") of a frequently used habit word.
     */
    @Nullable
    public static String lookupHabitWord(
            @Nullable Context ctx,
            @Nullable String token,
            @Nullable String prevWord) {
        if (token == null || token.length() < 2) return null;
        ensureLoaded(ctx);
        String lower = token.toLowerCase(Locale.ROOT);
        String tokenBase = stripDiacritics(lower);
        String prevLower = prevWord != null && !prevWord.isEmpty()
                ? prevWord.toLowerCase(Locale.ROOT)
                : null;

        String bestCandidate = null;
        int bestScore = 0;

        synchronized (LOCK) {
            if (WORD_COUNTS.containsKey(lower)) {
                return null;
            }
            for (Map.Entry<String, Integer> entry : WORD_COUNTS.entrySet()) {
                int count = entry.getValue();
                if (count < 2) continue;
                String candidate = entry.getKey();
                if (candidate.equals(lower)) continue;

                int ngramBoost = 0;
                if (prevLower != null) {
                    Integer ng = NGRAM_COUNTS.get(prevLower + " " + candidate);
                    if (ng != null) {
                        ngramBoost = ng * 5;
                    }
                }

                int score = 0;
                if (stripDiacritics(candidate).equals(tokenBase)) {
                    score = 1000 + count + ngramBoost;
                } else if (lower.length() >= 4 && count >= 3
                        && Math.abs(candidate.length() - lower.length()) <= 1
                        && isEditDistanceOne(lower, candidate)) {
                    score = count + ngramBoost;
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestCandidate = candidate;
                }
            }
        }

        if (bestCandidate == null) return null;
        if (token.equals(token.toUpperCase(Locale.ROOT)) && !token.equals(lower)) {
            return bestCandidate.toUpperCase(Locale.ROOT);
        }
        if (Character.isUpperCase(token.charAt(0)) && bestCandidate.length() > 0) {
            return Character.toUpperCase(bestCandidate.charAt(0)) + bestCandidate.substring(1);
        }
        return bestCandidate;
    }

    private static boolean isEditDistanceOne(String a, String b) {
        int la = a.length();
        int lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        int i = 0;
        int j = 0;
        int edits = 0;
        while (i < la && j < lb) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
            } else {
                edits++;
                if (edits > 1) return false;
                if (la > lb) {
                    i++;
                } else if (lb > la) {
                    j++;
                } else {
                    i++;
                    j++;
                }
            }
        }
        if (i < la || j < lb) {
            edits++;
        }
        return edits == 1;
    }

    public static void flushDuePending(long nowMs) {
        Context ctxToSave = null;
        synchronized (LOCK) {
            boolean changed = false;
            Iterator<PendingWord> it = PENDING_QUEUE.iterator();
            while (it.hasNext()) {
                PendingWord item = it.next();
                if (item.readyAtMs <= nowMs) {
                    commitPendingLocked(item);
                    it.remove();
                    changed = true;
                }
            }
            if (changed || sDirty) {
                sDirty = false;
                ctxToSave = sAppContext;
            }
        }
        if (ctxToSave != null) {
            saveToDisk(ctxToSave);
        }
    }

    public static void flushAllPending(@Nullable Context ctx) {
        ensureLoaded(ctx);
        Context ctxToSave = null;
        synchronized (LOCK) {
            boolean changed = !PENDING_QUEUE.isEmpty();
            for (PendingWord item : PENDING_QUEUE) {
                commitPendingLocked(item);
            }
            PENDING_QUEUE.clear();
            if (changed || sDirty) {
                sDirty = false;
                ctxToSave = sAppContext;
            }
        }
        if (ctxToSave != null) {
            saveToDisk(ctxToSave);
        }
    }

    private static void commitPendingLocked(PendingWord item) {
        String key = item.word.toLowerCase(Locale.ROOT);
        Integer prev = WORD_COUNTS.get(key);
        WORD_COUNTS.put(key, prev == null ? 1 : prev + 1);
        trimMap(WORD_COUNTS, MAX_WORDS);

        if (item.isBos) {
            Integer bos = BOS_COUNTS.get(key);
            BOS_COUNTS.put(key, bos == null ? 1 : bos + 1);
        }
        if (item.prevWord != null && !item.prevWord.isEmpty()) {
            String pair = item.prevWord.toLowerCase(Locale.ROOT) + " " + key;
            Integer ng = NGRAM_COUNTS.get(pair);
            NGRAM_COUNTS.put(pair, ng == null ? 1 : ng + 1);
            trimMap(NGRAM_COUNTS, MAX_NGRAMS);
        }
        sDirty = true;
    }

    @NonNull
    public static StatsSummary getStats(@Nullable Context ctx) {
        flushAllPending(ctx);
        synchronized (LOCK) {
            int vi = 0;
            int en = 0;
            int accented = 0;
            int unaccented = 0;
            int frequent = 0;
            for (Map.Entry<String, Integer> e : WORD_COUNTS.entrySet()) {
                String w = e.getKey();
                int c = e.getValue();
                if (hasVietnameseDiacritics(w)) {
                    vi++;
                    accented++;
                } else {
                    en++;
                    unaccented++;
                }
                if (c >= 3) {
                    frequent++;
                }
            }
            int highNgram = 0;
            for (Integer c : NGRAM_COUNTS.values()) {
                if (c >= 2) highNgram++;
            }
            return new StatsSummary(
                    vi,
                    en,
                    accented,
                    unaccented,
                    frequent,
                    NGRAM_COUNTS.size(),
                    BOS_COUNTS.size(),
                    highNgram,
                    AUTO_CORRECTIONS.size(),
                    sSentencesAnalyzed);
        }
    }

    @NonNull
    public static List<WordStat> listWords(@Nullable Context ctx, @Nullable Boolean vietnameseOnly) {
        flushAllPending(ctx);
        List<WordStat> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Map.Entry<String, Integer> e : WORD_COUNTS.entrySet()) {
                boolean isVi = hasVietnameseDiacritics(e.getKey());
                if (vietnameseOnly != null && vietnameseOnly != isVi) continue;
                out.add(new WordStat(e.getKey(), e.getValue(), isVi));
            }
        }
        Collections.sort(out, new Comparator<WordStat>() {
            @Override
            public int compare(WordStat a, WordStat b) {
                int cmp = Integer.compare(b.count, a.count);
                return cmp != 0 ? cmp : a.word.compareTo(b.word);
            }
        });
        return out;
    }

    @NonNull
    public static List<NgramStat> listNgrams(@Nullable Context ctx) {
        flushAllPending(ctx);
        List<NgramStat> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Map.Entry<String, Integer> e : NGRAM_COUNTS.entrySet()) {
                out.add(new NgramStat(e.getKey(), e.getValue()));
            }
        }
        Collections.sort(out, new Comparator<NgramStat>() {
            @Override
            public int compare(NgramStat a, NgramStat b) {
                int cmp = Integer.compare(b.count, a.count);
                return cmp != 0 ? cmp : a.pair.compareTo(b.pair);
            }
        });
        return out;
    }

    @NonNull
    public static List<CorrectionRule> listCorrections(@Nullable Context ctx) {
        flushAllPending(ctx);
        List<CorrectionRule> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Map.Entry<String, String> e : AUTO_CORRECTIONS.entrySet()) {
                out.add(new CorrectionRule(e.getKey(), e.getValue()));
            }
        }
        return out;
    }

    public static void deleteWord(@Nullable Context ctx, @NonNull String word) {
        ensureLoaded(ctx);
        synchronized (LOCK) {
            WORD_COUNTS.remove(word.toLowerCase(Locale.ROOT));
            BOS_COUNTS.remove(word.toLowerCase(Locale.ROOT));
            sDirty = false;
        }
        if (sAppContext != null) saveToDisk(sAppContext);
    }

    public static void deleteNgram(@Nullable Context ctx, @NonNull String pair) {
        ensureLoaded(ctx);
        synchronized (LOCK) {
            NGRAM_COUNTS.remove(pair.toLowerCase(Locale.ROOT));
            sDirty = false;
        }
        if (sAppContext != null) saveToDisk(sAppContext);
    }

    public static void deleteCorrection(@Nullable Context ctx, @NonNull String typo) {
        ensureLoaded(ctx);
        synchronized (LOCK) {
            AUTO_CORRECTIONS.remove(typo.toLowerCase(Locale.ROOT));
            sDirty = false;
        }
        if (sAppContext != null) saveToDisk(sAppContext);
    }

    public static void clearAll(@Nullable Context ctx) {
        ensureLoaded(ctx);
        synchronized (LOCK) {
            WORD_COUNTS.clear();
            NGRAM_COUNTS.clear();
            BOS_COUNTS.clear();
            AUTO_CORRECTIONS.clear();
            PENDING_QUEUE.clear();
            sSentencesAnalyzed = 0;
            sPrevCommittedWord = null;
            sAtSentenceStart = true;
            sLastDeletedWord = null;
            sLastDeletedAtMs = 0L;
            sDirty = false;
        }
        if (sAppContext != null) saveToDisk(sAppContext);
    }

    /** Pure helper: checks if a word contains Vietnamese diacritics or đ/Đ. */
    public static boolean hasVietnameseDiacritics(@Nullable String word) {
        if (word == null) return false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c > 127) {
                return true;
            }
        }
        return false;
    }

    /** Pure helper: validates whether (deleted -> retyped) is a plausible typo correction pair. */
    public static boolean isLikelyTypoPair(@Nullable String deleted, @Nullable String retyped) {
        if (deleted == null || retyped == null) return false;
        String a = deleted.trim().toLowerCase(Locale.ROOT);
        String b = retyped.trim().toLowerCase(Locale.ROOT);
        if (a.length() < 2 || b.length() < 2 || a.equals(b)) return false;
        String baseA = stripDiacritics(a);
        String baseB = stripDiacritics(b);
        int minLen = Math.min(baseA.length(), baseB.length());
        int maxDist = minLen <= 3 ? 1 : 2;
        if (Math.abs(baseA.length() - baseB.length()) > maxDist) return false;
        return editDistance(baseA, baseB) <= maxDist;
    }

    private static String stripDiacritics(String s) {
        String norm = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(norm.length());
        for (int i = 0; i < norm.length(); i++) {
            char c = norm.charAt(i);
            int type = Character.getType(c);
            if (type == Character.NON_SPACING_MARK) continue;
            if (c == 'đ') sb.append('d');
            else if (c == 'Đ') sb.append('d');
            else sb.append(c);
        }
        return sb.toString();
    }

    private static int editDistance(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    @Nullable
    public static String normalizeWord(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.length() < 2 || trimmed.length() > 32) return null;
        boolean hasLetter = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (c != '\'' && c != '-') {
                return null;
            }
        }
        return hasLetter ? trimmed : null;
    }

    private static boolean isSentenceEndingTrigger(@Nullable String trigger) {
        if (trigger == null || trigger.isEmpty()) return false;
        char c = trigger.charAt(0);
        return c == '\n' || c == '.' || c == '?' || c == '!';
    }

    private static void scheduleFlush() {
        try {
            if (Looper.getMainLooper() == null) return;
            if (sMainHandler == null) {
                sMainHandler = new Handler(Looper.getMainLooper());
            }
            sMainHandler.removeCallbacks(FLUSH_DUE_RUNNABLE);
            sMainHandler.postDelayed(FLUSH_DUE_RUNNABLE, PENDING_COMMIT_DELAY_MS + 250L);
        } catch (Throwable ignored) {}
    }

    private static <K, V> void trimMap(Map<K, V> map, int max) {
        while (map.size() > max) {
            Iterator<K> it = map.keySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    @Nullable
    private static File resolveStorageDir(@NonNull Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                Context dp = ctx.createDeviceProtectedStorageContext();
                if (dp != null && dp.getFilesDir() != null) {
                    return dp.getFilesDir();
                }
            } catch (Throwable ignored) {}
        }
        return ctx.getFilesDir();
    }

    private static void saveToDisk(@NonNull Context ctx) {
        String serialized;
        synchronized (LOCK) {
            serialized = serializeLocked();
        }
        try {
            File dir = resolveStorageDir(ctx);
            if (dir == null) return;
            File mainFile = new File(dir, FILE_NAME);
            File bakFile = new File(dir, BAK_NAME);
            if (mainFile.exists()) {
                // Keep backup of last good file
                try (FileInputStream in = new FileInputStream(mainFile);
                     FileOutputStream out = new FileOutputStream(bakFile)) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                } catch (Throwable ignored) {}
            }
            try (FileOutputStream out = new FileOutputStream(mainFile)) {
                out.write(serialized.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    private static void loadFromDiskLocked(@NonNull Context ctx) {
        try {
            File dir = resolveStorageDir(ctx);
            if (dir == null) return;
            File mainFile = new File(dir, FILE_NAME);
            if (!mainFile.exists() || mainFile.length() == 0) {
                mainFile = new File(dir, BAK_NAME);
            }
            if (!mainFile.exists() || mainFile.length() == 0) return;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(new FileInputStream(mainFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            deserializeLocked(sb.toString());
        } catch (Throwable ignored) {}
    }

    static String serializeLocked() {
        StringBuilder sb = new StringBuilder();
        sb.append("S\t").append(sSentencesAnalyzed).append('\n');
        for (Map.Entry<String, Integer> e : WORD_COUNTS.entrySet()) {
            sb.append("W\t").append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        for (Map.Entry<String, Integer> e : NGRAM_COUNTS.entrySet()) {
            sb.append("N\t").append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        for (Map.Entry<String, Integer> e : BOS_COUNTS.entrySet()) {
            sb.append("B\t").append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        for (Map.Entry<String, String> e : AUTO_CORRECTIONS.entrySet()) {
            sb.append("C\t").append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    static void deserializeLocked(@Nullable String content) {
        if (content == null || content.isEmpty()) return;
        WORD_COUNTS.clear();
        NGRAM_COUNTS.clear();
        BOS_COUNTS.clear();
        AUTO_CORRECTIONS.clear();
        sSentencesAnalyzed = 0;

        String[] lines = content.split("\n");
        for (String line : lines) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", 3);
            if (parts.length < 2) continue;
            try {
                switch (parts[0]) {
                    case "S":
                        sSentencesAnalyzed = Integer.parseInt(parts[1]);
                        break;
                    case "W":
                        if (parts.length == 3) WORD_COUNTS.put(parts[1], Integer.parseInt(parts[2]));
                        break;
                    case "N":
                        if (parts.length == 3) NGRAM_COUNTS.put(parts[1], Integer.parseInt(parts[2]));
                        break;
                    case "B":
                        if (parts.length == 3) BOS_COUNTS.put(parts[1], Integer.parseInt(parts[2]));
                        break;
                    case "C":
                        if (parts.length == 3) AUTO_CORRECTIONS.put(parts[1], parts[2]);
                        break;
                    default:
                        break;
                }
            } catch (NumberFormatException ignored) {}
        }
    }

    public static final class ImportResult {
        public final int wordsImported;
        public final int ngramsImported;
        public final int bosImported;
        public final int correctionsImported;
        public final int sentencesImported;

        ImportResult(int wordsImported, int ngramsImported, int bosImported,
                int correctionsImported, int sentencesImported) {
            this.wordsImported = wordsImported;
            this.ngramsImported = ngramsImported;
            this.bosImported = bosImported;
            this.correctionsImported = correctionsImported;
            this.sentencesImported = sentencesImported;
        }
    }

    /**
     * Exports all learned habit data (words, N-grams, BOS starters, auto-corrections, sentence count)
     * as a portable UTF-8 JSON document.
     */
    @NonNull
    public static String exportToJson(@Nullable Context ctx) {
        flushAllPending(ctx);
        synchronized (LOCK) {
            StringBuilder sb = new StringBuilder(2048);
            sb.append("{\n");
            sb.append("  \"format\": \"simpleapp_gboard_habits_v1\",\n");
            sb.append("  \"sentences\": ").append(sSentencesAnalyzed).append(",\n");
            sb.append("  \"words\": ");
            appendIntMapJson(sb, WORD_COUNTS);
            sb.append(",\n  \"ngrams\": ");
            appendIntMapJson(sb, NGRAM_COUNTS);
            sb.append(",\n  \"bos\": ");
            appendIntMapJson(sb, BOS_COUNTS);
            sb.append(",\n  \"corrections\": ");
            appendStringMapJson(sb, AUTO_CORRECTIONS);
            sb.append("\n}\n");
            return sb.toString();
        }
    }

    /**
     * Imports learned habit data from a JSON string exported by {@link #exportToJson(Context)}.
     *
     * @param merge if true, merges counts/rules into existing data; if false, replaces existing data.
     * @return summary of imported counts, or null if the input JSON is invalid.
     */
    @Nullable
    public static ImportResult importFromJson(@Nullable Context ctx, @Nullable String json, boolean merge) {
        if (json == null) return null;
        String trimmed = json.trim();
        if (trimmed.isEmpty() || trimmed.charAt(0) != '{') return null;

        ensureLoaded(ctx);
        int[] pos = new int[] { 1 };
        int len = trimmed.length();

        boolean recognized = false;
        int parsedSentences = 0;
        Map<String, Integer> parsedWords = new LinkedHashMap<>();
        Map<String, Integer> parsedNgrams = new LinkedHashMap<>();
        Map<String, Integer> parsedBos = new LinkedHashMap<>();
        Map<String, String> parsedCorrections = new LinkedHashMap<>();

        while (pos[0] < len) {
            skipWsAndCommas(trimmed, pos);
            if (pos[0] >= len || trimmed.charAt(pos[0]) == '}') break;
            if (trimmed.charAt(pos[0]) != '"') return null;
            String key = readJsonString(trimmed, pos);
            if (key == null) return null;
            skipWs(trimmed, pos);
            if (pos[0] >= len || trimmed.charAt(pos[0]) != ':') return null;
            pos[0]++;
            skipWs(trimmed, pos);
            if (pos[0] >= len) return null;

            switch (key) {
                case "format": {
                    String fmt = readJsonString(trimmed, pos);
                    if (fmt == null) return null;
                    if (fmt.startsWith("simpleapp_gboard_habits")) {
                        recognized = true;
                    }
                    break;
                }
                case "sentences": {
                    Integer val = readJsonInt(trimmed, pos);
                    if (val == null || val < 0) return null;
                    parsedSentences = val;
                    recognized = true;
                    break;
                }
                case "words": {
                    if (!readJsonIntMap(trimmed, pos, parsedWords)) return null;
                    recognized = true;
                    break;
                }
                case "ngrams": {
                    if (!readJsonIntMap(trimmed, pos, parsedNgrams)) return null;
                    recognized = true;
                    break;
                }
                case "bos": {
                    if (!readJsonIntMap(trimmed, pos, parsedBos)) return null;
                    recognized = true;
                    break;
                }
                case "corrections": {
                    if (!readJsonStringMap(trimmed, pos, parsedCorrections)) return null;
                    recognized = true;
                    break;
                }
                default: {
                    if (!skipJsonValue(trimmed, pos)) return null;
                    break;
                }
            }
        }

        if (!recognized) {
            return null;
        }

        Context ctxToSave;
        synchronized (LOCK) {
            if (!merge) {
                WORD_COUNTS.clear();
                NGRAM_COUNTS.clear();
                BOS_COUNTS.clear();
                AUTO_CORRECTIONS.clear();
                PENDING_QUEUE.clear();
                sSentencesAnalyzed = parsedSentences;
            } else {
                sSentencesAnalyzed += parsedSentences;
            }

            for (Map.Entry<String, Integer> e : parsedWords.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                int c = Math.max(1, e.getValue());
                Integer prev = WORD_COUNTS.get(k);
                WORD_COUNTS.put(k, prev == null ? c : prev + c);
            }
            trimMap(WORD_COUNTS, MAX_WORDS);

            for (Map.Entry<String, Integer> e : parsedNgrams.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                int c = Math.max(1, e.getValue());
                Integer prev = NGRAM_COUNTS.get(k);
                NGRAM_COUNTS.put(k, prev == null ? c : prev + c);
            }
            trimMap(NGRAM_COUNTS, MAX_NGRAMS);

            for (Map.Entry<String, Integer> e : parsedBos.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                int c = Math.max(1, e.getValue());
                Integer prev = BOS_COUNTS.get(k);
                BOS_COUNTS.put(k, prev == null ? c : prev + c);
            }

            for (Map.Entry<String, String> e : parsedCorrections.entrySet()) {
                String k = e.getKey().trim().toLowerCase(Locale.ROOT);
                String v = e.getValue().trim();
                if (!k.isEmpty() && !v.isEmpty()) {
                    AUTO_CORRECTIONS.put(k, v);
                }
            }
            trimMap(AUTO_CORRECTIONS, MAX_CORRECTIONS);

            sDirty = false;
            ctxToSave = sAppContext;
        }

        if (ctxToSave != null) {
            saveToDisk(ctxToSave);
        }

        return new ImportResult(
                parsedWords.size(),
                parsedNgrams.size(),
                parsedBos.size(),
                parsedCorrections.size(),
                parsedSentences);
    }

    private static void appendIntMapJson(StringBuilder sb, Map<String, Integer> map) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            appendJsonString(sb, e.getKey());
            sb.append(':').append(e.getValue());
        }
        sb.append('}');
    }

    private static void appendStringMapJson(StringBuilder sb, Map<String, String> map) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            appendJsonString(sb, e.getKey());
            sb.append(':');
            appendJsonString(sb, e.getValue());
        }
        sb.append('}');
    }

    private static void appendJsonString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }

    private static void skipWs(String s, int[] pos) {
        int len = s.length();
        while (pos[0] < len && s.charAt(pos[0]) <= ' ') pos[0]++;
    }

    private static void skipWsAndCommas(String s, int[] pos) {
        int len = s.length();
        while (pos[0] < len && (s.charAt(pos[0]) <= ' ' || s.charAt(pos[0]) == ',')) pos[0]++;
    }

    @Nullable
    private static String readJsonString(String s, int[] pos) {
        int len = s.length();
        if (pos[0] >= len || s.charAt(pos[0]) != '"') return null;
        pos[0]++;
        StringBuilder sb = new StringBuilder();
        while (pos[0] < len) {
            char c = s.charAt(pos[0]++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos[0] >= len) return null;
                char esc = s.charAt(pos[0]++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (pos[0] + 4 > len) return null;
                        try {
                            sb.append((char) Integer.parseInt(s.substring(pos[0], pos[0] + 4), 16));
                            pos[0] += 4;
                        } catch (NumberFormatException e) {
                            return null;
                        }
                        break;
                    default:
                        sb.append(esc);
                        break;
                }
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    @Nullable
    private static Integer readJsonInt(String s, int[] pos) {
        int len = s.length();
        int start = pos[0];
        if (pos[0] < len && s.charAt(pos[0]) == '-') pos[0]++;
        while (pos[0] < len && Character.isDigit(s.charAt(pos[0]))) pos[0]++;
        if (pos[0] == start) return null;
        try {
            return Integer.parseInt(s.substring(start, pos[0]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean readJsonIntMap(String s, int[] pos, Map<String, Integer> out) {
        int len = s.length();
        if (pos[0] >= len || s.charAt(pos[0]) != '{') return false;
        pos[0]++;
        while (pos[0] < len) {
            skipWsAndCommas(s, pos);
            if (pos[0] >= len) return false;
            if (s.charAt(pos[0]) == '}') {
                pos[0]++;
                return true;
            }
            String k = readJsonString(s, pos);
            if (k == null) return false;
            skipWs(s, pos);
            if (pos[0] >= len || s.charAt(pos[0]) != ':') return false;
            pos[0]++;
            skipWs(s, pos);
            Integer v = readJsonInt(s, pos);
            if (v == null) return false;
            if (!k.isEmpty() && v > 0) out.put(k, v);
        }
        return false;
    }

    private static boolean readJsonStringMap(String s, int[] pos, Map<String, String> out) {
        int len = s.length();
        if (pos[0] >= len || s.charAt(pos[0]) != '{') return false;
        pos[0]++;
        while (pos[0] < len) {
            skipWsAndCommas(s, pos);
            if (pos[0] >= len) return false;
            if (s.charAt(pos[0]) == '}') {
                pos[0]++;
                return true;
            }
            String k = readJsonString(s, pos);
            if (k == null) return false;
            skipWs(s, pos);
            if (pos[0] >= len || s.charAt(pos[0]) != ':') return false;
            pos[0]++;
            skipWs(s, pos);
            String v = readJsonString(s, pos);
            if (v == null) return false;
            if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
        }
        return false;
    }

    private static boolean skipJsonValue(String s, int[] pos) {
        int len = s.length();
        skipWs(s, pos);
        if (pos[0] >= len) return false;
        char c = s.charAt(pos[0]);
        if (c == '"') return readJsonString(s, pos) != null;
        if (c == '{' || c == '[') {
            char open = c;
            char close = c == '{' ? '}' : ']';
            int depth = 0;
            while (pos[0] < len) {
                char ch = s.charAt(pos[0]);
                if (ch == '"') {
                    if (readJsonString(s, pos) == null) return false;
                    continue;
                }
                pos[0]++;
                if (ch == open) depth++;
                else if (ch == close) {
                    depth--;
                    if (depth == 0) return true;
                }
            }
            return false;
        }
        while (pos[0] < len) {
            char ch = s.charAt(pos[0]);
            if (ch == ',' || ch == '}' || ch == ']' || ch <= ' ') return true;
            pos[0]++;
        }
        return true;
    }
}
