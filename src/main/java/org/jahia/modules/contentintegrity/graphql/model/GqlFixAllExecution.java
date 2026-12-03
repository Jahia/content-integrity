package org.jahia.modules.contentintegrity.graphql.model;

import graphql.ErrorType;
import io.reactivex.Flowable;
import org.apache.commons.lang.StringUtils;
import org.jahia.bin.filters.jcr.JcrSessionFilter;
import org.jahia.modules.graphql.provider.dxm.BaseGqlClientException;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * A fix of all the errors matching filters, run in the background, so that its progress can be followed: the number of
 * errors processed so far, then its outcome once it is over. A single one runs at a time on given results.
 */
public class GqlFixAllExecution {

    private static final Logger logger = LoggerFactory.getLogger(GqlFixAllExecution.class);
    private static final long PROGRESS_INTERVAL_MS = 1000L;
    private static final int KEPT_EXECUTIONS = 50;

    enum Status {
        RUNNING("running"),
        FINISHED("finished"),
        FAILED("failed"),
        UNKNOWN("Unknown execution ID");

        private final String description;

        Status(String description) {
            this.description = description;
        }

        String getDescription() {
            return description;
        }
    }

    // The executions, the oldest first: beyond the limit, the oldest one is forgotten once it is over
    private static final Map<String, GqlFixAllExecution> executions = Collections.synchronizedMap(new LinkedHashMap<String, GqlFixAllExecution>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, GqlFixAllExecution> eldest) {
            return size() > KEPT_EXECUTIONS && eldest.getValue().status != Status.RUNNING;
        }
    });

    private final String id;
    private final String resultsID;
    private final int total;
    // Written by the thread of the execution only, read by the queries and the subscriptions
    private volatile int processed, fixed, failed, skipped;
    private volatile GqlFixAllErrorsResult result;
    private volatile String failure;
    private volatile Status status = Status.RUNNING;

    private GqlFixAllExecution(String resultsID, int total) {
        this.id = UUID.randomUUID().toString();
        this.resultsID = resultsID;
        this.total = total;
    }

    /**
     * Starts the fix of all the errors of the results in the background, and returns the ID of its execution
     */
    static String start(GqlScanResults results) {
        final String resultsID = results.getResultsID();
        final GqlFixAllExecution execution = new GqlFixAllExecution(resultsID, results.getErrorCount());
        synchronized (executions) {
            checkNotRunning(resultsID);
            executions.put(execution.id, execution);
        }

        final JahiaUser currentUser = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentUser();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            BundleUtils.getOsgiService(JCRSessionFactory.class, null).setCurrentUser(currentUser);
            try {
                // The outcome is set before the status, so that a client which reads the status finds it
                execution.result = results.fixAll(execution);
                execution.status = Status.FINISHED;
            } catch (RuntimeException e) {
                logger.error("The fix of all the errors of the results {} failed", resultsID, e);
                execution.failure = e.getMessage();
                execution.status = Status.FAILED;
            } finally {
                JcrSessionFilter.endRequest();
            }
        });
        // The thread ends with its task
        executor.shutdown();
        return execution.id;
    }

    /**
     * Refuses a fix on results whose errors are being fixed by a fix of all the errors: both would change the same errors
     */
    static void checkNotRunning(String resultsID) {
        if (getRunning(resultsID) != null) {
            throw new BaseGqlClientException("The errors of the results " + resultsID + " are being fixed by a fix of all the errors: " +
                    "wait until it is over", ErrorType.DataFetchingException);
        }
    }

    private static GqlFixAllExecution getRunning(String resultsID) {
        if (StringUtils.isBlank(resultsID)) return null;
        synchronized (executions) {
            return executions.values().stream()
                    .filter(e -> e.status == Status.RUNNING && StringUtils.equals(e.resultsID, resultsID))
                    .findFirst()
                    .orElse(null);
        }
    }

    // Called by the thread of the execution after each error
    void onProgress(GqlFixAllErrorsResult current) {
        fixed = current.getFixed();
        failed = current.getFailed();
        skipped = current.getSkipped() + current.getAlreadyFixed();
        processed = fixed + failed + skipped;
    }

    /**
     * The progress of an execution, given by its ID, or else the one which runs on the results: null if there is none
     */
    static GqlFixAllProgress read(String executionID, String resultsID) {
        final GqlFixAllExecution execution = StringUtils.isNotBlank(executionID) ? executions.get(executionID) : getRunning(resultsID);
        return execution == null ? null : execution.snapshot();
    }

    private GqlFixAllProgress snapshot() {
        // The status first: the outcome is set before it
        final Status currentStatus = status;
        return new GqlFixAllProgress(id, currentStatus.getDescription(), resultsID, total, processed, fixed, failed, skipped,
                currentStatus == Status.FINISHED ? result : null, failure);
    }

    /**
     * Follows an execution: an event when it has processed new errors, at most every second, then a last one once it is
     * over, with its outcome. An unknown execution gets a single event, whose status tells it.
     */
    public static Publisher<GqlFixAllProgress> follow(String executionID) {
        return Flowable.defer(() -> {
            // The number of errors processed at the previous event, -1 before the first one
            final int[] sent = {-1};
            return Flowable.interval(0L, PROGRESS_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    .concatMap(tick -> {
                        final GqlFixAllExecution execution = executions.get(executionID);
                        final GqlFixAllProgress progress = execution == null ? unknown(executionID) : execution.snapshot();
                        if (progress.isRunning() && progress.getProcessed() == sent[0]) return Flowable.<GqlFixAllProgress>empty();
                        sent[0] = progress.getProcessed();
                        return Flowable.just(progress);
                    })
                    .takeUntil(progress -> !progress.isRunning());
        });
    }

    private static GqlFixAllProgress unknown(String executionID) {
        return new GqlFixAllProgress(executionID, Status.UNKNOWN.getDescription(), null, 0, 0, 0, 0, 0, null, null);
    }
}
