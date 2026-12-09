package org.jahia.modules.contentintegrity.graphql.model;

import io.reactivex.Flowable;
import org.jahia.modules.contentintegrity.api.FixAllProgress;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.osgi.BundleUtils;
import org.reactivestreams.Publisher;

import java.util.concurrent.TimeUnit;

/**
 * Follows a fix of all the errors matching filters, run in the background by the {@link ScanResultsService}
 */
public final class GqlFixAllExecution {

    private static final long PROGRESS_INTERVAL_MS = 1000L;

    private GqlFixAllExecution() {
    }

    /**
     * Follows an execution: an event when it has processed new errors, at most every second, then a last one once it is
     * over, with its outcome. An unknown execution gets a single event, whose status tells it.
     */
    public static Publisher<GqlFixAllProgress> follow(String executionID) {
        return Flowable.defer(() -> {
            final ScanResultsService resultsService = BundleUtils.getOsgiService(ScanResultsService.class, null);
            // The number of errors processed at the previous event, -1 before the first one
            final int[] sent = {-1};
            return Flowable.interval(0L, PROGRESS_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    .concatMap(tick -> {
                        final FixAllProgress current = resultsService.getFixAllProgress(executionID, null);
                        final GqlFixAllProgress progress = current == null ? GqlFixAllProgress.unknown(executionID) : new GqlFixAllProgress(current);
                        if (progress.isRunning() && progress.getProcessed() == sent[0]) return Flowable.<GqlFixAllProgress>empty();
                        sent[0] = progress.getProcessed();
                        return Flowable.just(progress);
                    })
                    .takeUntil(progress -> !progress.isRunning());
        });
    }
}
