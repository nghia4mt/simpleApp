package app.morphe.extension.gboard.privacy;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;

import androidx.annotation.Nullable;

import java.util.List;

import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Blocks Google/Gboard background trackers, telemetry workers, and federated training jobs.
 * Adapted from GBrams's GBramsPowerController.
 */
public final class GboardTrackerBlocker {
    private static final String[] BLOCKED_TOKENS = {
            "DailyPingWorker",
            "PeriodicTaskWorker",
            "MaintenanceTaskWorker",
            "SuperpacksGcWorker",
            "ExpressionDataPrunePeriodicWorker",
            "DirectoryAutoCleanerTaskWorker",
            "EmojiKitchenDataCleanupWorker",
            "CleanupDynamicLanguagesPeriodicWorker",
            "MddMetadataCleanupWorker",
            "MDDTaskScheduler$Worker",
            "ImageFileCleanupWorker",
            "DiagnosticsWorker",
            "PeriodicWorker",
            "CleanupWorker",
            "AutoCleaner",
            "trainingcache",
            "InAppJobService",
            "InAppTrainingService",
            "LifeboatReceiver",
            "Phenotype",
            "clearcut",
            "primes",
            "telemetry",
            "metrics"
    };

    private GboardTrackerBlocker() {}

    public static boolean isTrackersDisabled() {
        return GboardSettings.isTrackersDisabled();
    }

    /**
     * Called on Application.onCreate() to cancel any persisted tracker/training/periodic jobs
     * left over from earlier runs.
     */
    public static void onApplicationCreate(@Nullable final Application app) {
        if (app == null) return;
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (GboardSettings.isTrackersDisabled(app)) {
                            cancelBlockedJobs(app);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    /**
     * WorkManager SystemJobScheduler gate: returns false to block tracker/telemetry/training workers.
     */
    public static boolean shouldAllowWorkManagerJob(@Nullable String workerClassName) {
        if (!GboardSettings.isTrackersDisabled()) {
            return true;
        }
        if (workerClassName == null || workerClassName.isEmpty()) {
            return false;
        }
        return !matchesBlockedToken(workerClassName);
    }

    private static boolean matchesBlockedToken(@Nullable String value) {
        if (value == null || value.isEmpty()) return false;
        String lower = value.toLowerCase();
        for (String token : BLOCKED_TOKENS) {
            if (lower.contains(token.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    public static void cancelBlockedJobs(@Nullable Context ctx) {
        if (ctx == null) return;
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            List<JobInfo> pending = js.getAllPendingJobs();
            if (pending == null) return;
            for (JobInfo info : pending) {
                if (info == null) continue;
                boolean cancel = info.isPeriodic();
                ComponentName service = info.getService();
                if (!cancel && service != null && matchesBlockedToken(service.getClassName())) {
                    cancel = true;
                }
                if (!cancel) {
                    PersistableBundle extras = info.getExtras();
                    if (extras != null) {
                        for (String key : extras.keySet()) {
                            Object val = extras.get(key);
                            if (val instanceof String && matchesBlockedToken((String) val)) {
                                cancel = true;
                                break;
                            }
                        }
                    }
                }
                if (cancel) {
                    js.cancel(info.getId());
                }
            }
        } catch (Throwable ignored) {}
    }
}
