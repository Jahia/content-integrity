package org.jahia.modules.contentintegrity.api;

/**
 * The state of a fix of all the errors started by {@link ScanResultsService#startFixAll}, read at a given time.
 */
public final class FixAllProgress {

    /**
     * The status of a fix of all the errors
     */
    public enum Status {
        RUNNING("running"),
        FINISHED("finished"),
        FAILED("failed");

        private final String description;

        Status(String description) {
            this.description = description;
        }

        /**
         * @return the status in lower case, as the GraphQL API returns it
         */
        public String getDescription() {
            return description;
        }
    }

    private final String id;
    private final Status status;
    private final String resultsID;
    private final int total;
    private final int processed;
    private final int fixed;
    private final int failed;
    private final int skipped;
    private final FixAllOutcome outcome;
    private final String failure;

    /**
     * Created by the service which runs the fixes.
     */
    public FixAllProgress(String id, Status status, String resultsID, int total, int processed, int fixed, int failed, int skipped,
                          FixAllOutcome outcome, String failure) {
        this.id = id;
        this.status = status;
        this.resultsID = resultsID;
        this.total = total;
        this.processed = processed;
        this.fixed = fixed;
        this.failed = failed;
        this.skipped = skipped;
        this.outcome = outcome;
        this.failure = failure;
    }

    public String getID() {
        return id;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isRunning() {
        return status == Status.RUNNING;
    }

    /**
     * @return the identifier of the results whose errors are fixed
     */
    public String getResultsID() {
        return resultsID;
    }

    /**
     * @return the number of errors which matched the filters when the fix was started
     */
    public int getTotal() {
        return total;
    }

    /**
     * @return the number of errors processed so far: fixed, not fixed or skipped
     */
    public int getProcessed() {
        return processed;
    }

    public int getFixed() {
        return fixed;
    }

    public int getFailed() {
        return failed;
    }

    /**
     * @return the number of errors skipped so far, the ones already fixed included
     */
    public int getSkipped() {
        return skipped;
    }

    /**
     * @return the outcome of the fix once it is finished, or else null
     */
    public FixAllOutcome getOutcome() {
        return outcome;
    }

    /**
     * @return why the fix has failed, when its status is {@link Status#FAILED}
     */
    public String getFailure() {
        return failure;
    }
}
